"""Exercise ASR-05/07/08 with synthetic data in a disposable local cluster only."""
import argparse
from email import policy
from email.parser import BytesParser
import json
import os
from pathlib import Path
import queue
import secrets
import subprocess
import tempfile
import time

from aiosmtpd.controller import Controller
from cryptography.fernet import Fernet, InvalidToken
import psycopg
from psycopg import sql
import requests

import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "runner"))

from bbtest.acceptance import Acceptance
from bbtest.common import digest
from bbtest.contracts import verification_code
from bbtest.fixtures import Fixtures
from check_asr_recovery import local_cluster, port


class Inbox:
    def __init__(self):
        self.messages = queue.Queue()

    async def handle_DATA(self, server, session, envelope):
        msg = BytesParser(policy=policy.default).parsebytes(envelope.content)
        self.messages.put((envelope.rcpt_tos, msg.get_body(("plain",)).get_content()))
        return "250 OK"


def verify_email(a, inbox=None):
    email = secrets.token_hex(8) + "@acceptance.example"
    a.registration(email)
    if inbox is None:
        code = a.otp(email)
    else:
        recipients, body = inbox.messages.get(timeout=30)
        assert recipients == [email]
        code = verification_code(body)
    assert code
    a.request("POST", "/api/auth/verify-email", None,
              {"email": email, "code": code, "password": a.fx.password}, 204)


def hold(a, minutes):
    trip, _ = a.fx.new_trip()
    key = secrets.token_hex(16)
    _, ticket = a.book(trip, expected=201, key=key)
    return trip, key, ticket["id"], minutes


def check_holds(a, holds):
    for trip, key, bid, minutes in holds:
        _, replay = a.book(trip, expected=201, key=key)
        assert replay["id"] == bid and replay["status"] == "HELD"
        assert a.counts(trip)[:3] == (39, 1, 1)
        with a.rt.connect() as conn:
            row = conn.execute("SELECT extract(epoch FROM hold_expires_at-booked_at), total_amount "
                               "FROM bookings WHERE id=%s", (bid,)).fetchone()
            assert row == (minutes * 60, 150000), (minutes, row)


def pending_notice(a):
    trip, _ = a.fx.new_trip()
    _, ticket = a.book(trip, expected=201)
    a.request("POST", f"/api/bookings/{ticket['id']}/confirm", expected=200)
    a.request("DELETE", f"/api/admin/trips/{trip}", "ADMIN", expected=200)
    with a.rt.connect() as conn:
        jobs = conn.execute("SELECT id FROM notification_jobs WHERE kind='TRIP_CANCELLED' "
                            "AND finished_at IS NULL").fetchall()
        assert len(jobs) == 1
    return ticket, jobs[0][0]


def check_notice(a, pending):
    ticket, job = pending
    a.otp(a.fx.data["principals"]["USER"]["email"], timeout=100,
          find=lambda text: ticket["bookingCode"] in text)
    for _ in range(50):
        with a.rt.connect() as conn:
            done = conn.execute("SELECT finished_at IS NOT NULL AND failed_at IS NULL "
                                "FROM notification_jobs WHERE id=%s", (job,)).fetchone()
        if done == (True,):
            break
        time.sleep(.1)
    assert done == (True,)
    _, refunded = a.request("POST", f"/api/admin/bookings/{ticket['id']}/refund", "ADMIN", expected=200)
    assert refunded["status"] == "REFUNDED"


def contract(rt):
    response = requests.get(rt.url + "/v3/api-docs", timeout=30)
    response.raise_for_status()
    data = response.json()
    return data["paths"], data["components"]


def reject_mismatched_history(rt, old):
    """Verify the old worker cannot start against V1–V5 before exercising paired rollback."""
    rt.stop(rt.app)
    current = rt.jar
    log = rt.logs / "backend.log"
    offset = log.stat().st_size
    rt.jar = old
    try:
        rt.start_app()
    except RuntimeError:
        assert rt.app.poll() is not None
        with log.open("rb") as stream:
            stream.seek(offset)
            assert b"migration checksum mismatch" in stream.read().lower()
        print("Mismatched V14 application on V5 database rejected by Flyway PASS")
    else:
        raise AssertionError("Unexpectedly accepted mismatched migration history")
    finally:
        rt.stop(rt.app)
        rt.jar = current
    rt.start_app()


def inspect_data(rt, versions):
    """Compare every row and sequence, excluding only the target's own Flyway metadata."""
    rows = {}
    with rt.connect() as conn:
        history = conn.execute("SELECT version,success FROM flyway_schema_history "
                               "ORDER BY installed_rank").fetchall()
        assert history == [(str(i), True) for i in range(1, versions + 1)], history
        for schema, name, kind in conn.execute("""
                SELECT nspname,relname,relkind FROM pg_class c JOIN pg_namespace n ON c.relnamespace=n.oid
                WHERE nspname IN ('public','audit') AND relkind IN ('r','S')
                  AND relname <> 'flyway_schema_history'""").fetchall():
            query = ("SELECT last_value,is_called FROM {}" if kind == "S" else
                     "SELECT to_jsonb(t)::text FROM {} t ORDER BY 1")
            rows[schema, name] = conn.execute(sql.SQL(query).format(sql.Identifier(schema, name))).fetchall()
    assert rows["public", "users"] and rows["audit", "audit_log"]
    return rows


def denied(conn, query):
    try:
        with conn.transaction():
            conn.execute(query)
    except psycopg.errors.InsufficientPrivilege:
        return
    raise AssertionError("Unexpected SQL privilege: " + query)


def protected_backup(rt, pg, db_env):
    # Keep the key in the test process only. Store only ciphertext in an isolated test vault.
    dump = subprocess.run([pg / "pg_dump", "-Fc", "--data-only", "--exclude-table=public.flyway_schema_history",
                           "-d", rt.db], env=db_env, stdout=subprocess.PIPE, check=True).stdout
    assert dump.startswith(b"PGDMP")
    key = Fernet(Fernet.generate_key())
    with psycopg.connect(**dict(rt.dsn, dbname="postgres"), autocommit=True) as conn:
        conn.execute("CREATE TABLE IF NOT EXISTS archive (name text PRIMARY KEY, payload bytea NOT NULL)")
        conn.execute("REVOKE ALL ON archive FROM PUBLIC")
        conn.execute("GRANT SELECT ON archive TO restore_reader")
        conn.execute("INSERT INTO archive VALUES (%s,%s)", (rt.db, key.encrypt(dump)))
        conn.execute(sql.SQL("SET ROLE {}").format(sql.Identifier(rt.role)))
        denied(conn, "SELECT payload FROM archive")
        conn.execute("RESET ROLE")
        conn.execute("SET ROLE restore_reader")
        denied(conn, "DELETE FROM archive WHERE false")
        encrypted, = conn.execute("SELECT payload FROM archive WHERE name=%s", (rt.db,)).fetchone()
    for cipher, value in [(Fernet(Fernet.generate_key()), encrypted), (key, encrypted[:-8])]:
        try:
            cipher.decrypt(value)
        except InvalidToken:
            continue
        raise AssertionError("Invalid backup or key was accepted")
    recovered = key.decrypt(encrypted)
    assert recovered == dump
    print("Encrypted dump, role checks, wrong key and truncated backup PASS")
    return recovered


def verify_access(a):
    rt = a.rt
    with psycopg.connect(**dict(rt.dsn, user=rt.role, password=rt.password)) as conn:
        assert conn.execute("SELECT count(*) FROM audit.audit_log").fetchone()[0] > 0
        for query in ("UPDATE audit.audit_log SET action=action WHERE false",
                      "DELETE FROM audit.audit_log WHERE false", "TRUNCATE audit.audit_log"):
            denied(conn, query)
    path = "/api/admin/audit-logs"
    for role, status in [(None, 401), ("USER", 403), ("ADMIN", 200)]:
        _, events = a.request("GET", path, role, expected=status)
    assert events and all("metadata" not in event for event in events)
    user = a.fx.data["principals"]["USER"]
    a.request("POST", "/api/auth/login", None, {"email": user["email"], "password": a.fx.password}, 200)
    t = a.fx.data["trips"][0]
    _, found = a.request("GET", f"/api/trips?originId={t['origin']}&destinationId={t['destination']}"
                         f"&departureDate={t['date']}", None, expected=200)
    assert any(x["id"] == t["id"] for x in found)


def transition(a, pg, target, source_versions, target_versions, holds, pending, expected_contract):
    rt = a.rt
    start = time.monotonic()
    rt.stop(rt.app)
    before = inspect_data(rt, source_versions)
    env = {k: v for k, v in os.environ.items() if not k.startswith("PG")}
    env.update(PGHOST="127.0.0.1", PGPORT=str(rt.pg_port), PGUSER="postgres", PGPASSWORD=rt.dsn["password"])
    dump = protected_backup(rt, pg, env)
    rt.db += "_next"
    with psycopg.connect(**dict(rt.dsn, dbname="postgres"), autocommit=True) as conn:
        conn.execute(sql.SQL("CREATE DATABASE {}").format(sql.Identifier(rt.db)))
    rt.dsn["dbname"] = rt.db
    rt.jar = target
    # Flyway owns the schema and history on the fresh database. No repair or history edits.
    rt.start_app()
    rt.stop(rt.app)
    with rt.connect() as conn:
        conn.execute("DELETE FROM roles")
        conn.execute("DELETE FROM catalogue_revision")
    subprocess.run([pg / "pg_restore", "--data-only", "--single-transaction", "--disable-triggers",
                    "-d", rt.db], env=env, input=dump, check=True)
    after = inspect_data(rt, target_versions)
    assert before.keys() == after.keys()
    for name in before:
        assert before[name] == after[name], name
    assert a.fx.verify()["status"] == "PASS"
    print(f"V{target_versions} restored {len(after)} tables/sequences with identical data, seat/money checks PASS")
    rt.start_mail()
    rt.start_app()
    assert contract(rt) == expected_contract
    verify_access(a)
    check_holds(a, holds)
    check_notice(a, pending)
    assert a.fx.verify()["status"] == "PASS"
    with rt.connect() as conn:
        assert conn.execute("SELECT count(*) FROM notification_jobs WHERE finished_at IS NULL").fetchone() == (0,)
    print(f"V{target_versions} API, old holds, worker delivery, refund and audit PASS in {time.monotonic()-start:.2f}s")


def run(root, old, current, pg, mailpit):
    assert digest(current) != digest(old)
    print("Current JAR", digest(current))
    with local_cluster(root, old, pg, mailpit) as (rt, _, _):
        # Fixtures use the cluster owner. The application always uses a distinct restricted login.
        rt.dsn["user"] = "postgres"
        rt.password = secrets.token_urlsafe(24)
        with rt.connect() as conn:
            conn.execute("CREATE ROLE restore_reader NOLOGIN")
            conn.execute(sql.SQL("ALTER ROLE {} PASSWORD {}").format(
                sql.Identifier(rt.role), sql.Literal(rt.password)))
            conn.execute(sql.SQL("ALTER DATABASE {} OWNER TO postgres").format(sql.Identifier(rt.db)))
        opts = rt.config["overrides"] = dict(DB_MIGRATION_USERNAME="postgres",
                                            DB_MIGRATION_PASSWORD=rt.dsn["password"], API_DOCS_ENABLED="true")
        rt.start_app()
        fx = Fixtures(rt)
        fx.prepare(snapshot=False)
        a = Acceptance(rt, fx)
        original = contract(rt)
        holds = [hold(a, 10)]
        rt.stop(rt.mail)
        pending = pending_notice(a)
        transition(a, pg, current, 14, 5, holds, pending, original)

        reject_mismatched_history(rt, old)
        verify_email(a)
        holds.append(hold(a, 10))
        check_holds(a, holds)
        opts["SPRING_APPLICATION_JSON"] = json.dumps({"booking.hold-minutes": 15})
        rt.restart_app()
        holds.append(hold(a, 15))
        check_holds(a, holds)
        verify_email(a)
        print("Hold duration 10 to 15 minutes, old tickets and Mailpit verification PASS")

        inbox = Inbox()
        server = Controller(inbox, hostname="127.0.0.1", port=port())
        server.start()
        try:
            rt.stop(rt.mail)
            opts["SMTP_PORT"] = str(server.port)
            rt.restart_app()
            verify_email(a, inbox)
            holds.append(hold(a, 15))
            check_holds(a, holds)
            print("SMTP switch to aiosmtpd, OTP verification and hold policy PASS")
        finally:
            server.stop()
        pending = pending_notice(a)
        del opts["SMTP_PORT"], opts["SPRING_APPLICATION_JSON"]
        transition(a, pg, old, 5, 14, holds, pending, original)
        holds.append(hold(a, 10))
        check_holds(a, holds)
        assert fx.verify()["status"] == "PASS"
        print("Post-rollback write and reconciliation PASS")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("old_jar", type=Path)
    parser.add_argument("current_jar", type=Path)
    parser.add_argument("--pg-bin", required=True, type=Path)
    parser.add_argument("--mailpit", required=True, type=Path)
    args = parser.parse_args()
    if not __debug__:
        parser.error("Assertions must be enabled")
    with tempfile.TemporaryDirectory(prefix="busbooking-transition-") as tmp:
        run(Path(tmp), args.old_jar.resolve(strict=True), args.current_jar.resolve(strict=True),
            args.pg_bin.resolve(strict=True), args.mailpit.resolve(strict=True))
