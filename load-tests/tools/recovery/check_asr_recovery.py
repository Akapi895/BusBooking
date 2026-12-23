"""Local ASR-01/04/05 checks. Only control a new, private PostgreSQL cluster."""
import argparse
import base64
import hashlib
import hmac
import os
from pathlib import Path
import secrets
import socket
import struct
import subprocess
import tempfile
import time
from concurrent.futures import ThreadPoolExecutor
from contextlib import contextmanager
from copy import copy

import psycopg
import requests
from psycopg import sql

import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "runner"))

from bbtest.acceptance import Acceptance
from bbtest.common import digest
from bbtest.contracts import reset_code
from bbtest.fixtures import Fixtures
from bbtest.runtime import Runtime


def port():
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        return sock.getsockname()[1]


class LocalApi(Runtime):
    def app_env(self):
        return dict(super().app_env(), SERVER_ADDRESS="127.0.0.1", **self.config.get("overrides", {}))

    def start_app(self):
        self.free_port(self.app_port)
        with (self.logs / "backend.log").open("ab") as log:
            self.app = subprocess.Popen(
                ["java", "-Duser.timezone=UTC", "-XX:TieredStopAtLevel=1", "-jar", str(self.jar)],
                env=self.app_env(), cwd=self.root, stdout=log, stderr=log)
        self.wait_http(self.url + "/readyz", self.app)


def durability(api, stop_db, start_db):
    trip, _ = api.fx.new_trip(3)
    key, blocked = secrets.token_hex(16), secrets.token_hex(16)
    _, booking = api.book(trip, expected=201, key=key)
    bid = booking["id"]
    uid = api.fx.data["principals"]["USER"]["id"]
    api.request("POST", f"/api/bookings/{bid}/confirm", expected=200)

    def reconcile():
        assert api.counts(trip)[:3] == (2, 1, 1)
        with api.rt.connect() as conn:
            rows = conn.execute("""
                SELECT b.id, b.user_id, b.status, b.quantity, b.unit_price, b.total_amount, k.request_key
                FROM bookings b JOIN booking_idempotency k ON k.booking_id=b.id AND k.user_id=b.user_id
                WHERE b.trip_id=%s OR k.request_key=%s
                """, (trip, blocked)).fetchall()
            assert rows == [(bid, uid, "CONFIRMED", 1, 150000, 150000, key)]
            assert conn.execute("SELECT count(*) FROM booking_idempotency WHERE request_key=%s",
                                (blocked,)).fetchone() == (0,)

    def replay():
        reconcile()
        _, result = api.book(trip, expected=201, key=key)
        assert result["id"] == bid and result["status"] == "CONFIRMED"
        reconcile()

    reconcile()
    api.rt.restart_app()
    replay()
    print("API restart and confirmed booking replay PASS", flush=True)
    # Reuse the pool across outages. Alternate the first borrower of a stale connection.
    for attempt in range(5):
        stop_db()
        try:
            for write in ((True, False) if attempt % 2 == 0 else (False, True)):
                if write:
                    _, error = api.book(trip, expected=503, key=blocked, timeout=10)
                else:
                    _, error = api.request("GET", f"/api/trips/{trip}", None, expected=503, timeout=10)
                # Acceptance.request also checks Retry-After: 1 for SERVICE_UNAVAILABLE.
                assert error["error"] == "SERVICE_UNAVAILABLE"
        finally:
            start_db()
            reconcile()
        api.rt.wait_http(api.rt.url + "/readyz", api.rt.app)
        replay()
        print(f"PostgreSQL outage {attempt + 1}/5 GET and POST 503 Retry-After: 1, restart and replay PASS",
              flush=True)
    api.book(trip, expected=201, key=blocked)
    assert api.counts(trip)[:3] == (1, 2, 2)
    print("New hold after reconciliation PASS", flush=True)
    cancel_trip(api, trip)


def cancel_trip(api, trip):
    """One confirmed ticket and one hold must roll back together with the outbox."""
    def state():
        with api.rt.connect() as conn:
            bookings = conn.execute("SELECT id,status FROM bookings WHERE trip_id=%s ORDER BY id",
                                    (trip,)).fetchall()
            jobs = conn.execute("SELECT count(*) FROM notification_jobs WHERE kind='TRIP_CANCELLED'").fetchone()
            return api.counts(trip), bookings, jobs[0]

    before = state()
    assert [row[1] for row in before[1]] == ["CONFIRMED", "HELD"]
    path = f"/api/admin/trips/{trip}"
    with api.rt.connect() as conn:
        conn.execute("ALTER TABLE notification_jobs ADD CONSTRAINT test_outbox_failure CHECK (kind <> 'TRIP_CANCELLED')")
    try:
        status, _ = api.request("DELETE", path, "ADMIN", expected=(409, 500, 503))
        assert state() == before
    finally:
        with api.rt.connect() as conn:
            conn.execute("ALTER TABLE notification_jobs DROP CONSTRAINT test_outbox_failure")
    api.request("DELETE", path, "ADMIN", expected=200)
    counts, bookings, jobs = state()
    assert counts == (3, 2, 0, "CANCELLED")
    assert bookings == [(before[1][0][0], "REFUND_PENDING"), (before[1][1][0], "CANCELLED")]
    assert jobs == before[2] + 1
    print(f"Outbox failure HTTP {status}, cancellation rollback and retry PASS", flush=True)


def admin_action(api, email, action):
    # Execute the same transactional block as AdminEnrollmentIntegrationTest.
    script = (Path(__file__).resolve().parents[3] / "deploy/admin-account.sql").read_text(encoding="utf-8")
    setup = secrets.token_hex(12).upper()
    with api.rt.connect() as conn:
        for name, value in (("admin_action", action), ("account_email", email),
                            ("change_ref", "ASR-04-test"), ("setup_code", setup)):
            conn.execute("SELECT set_config(%s,%s,true)", ("busbooking." + name, value))
        conn.execute(script[script.index("DO $admin_operation$"):script.rindex("COMMIT;")])
    return setup


def totp(secret, step):
    key = base64.b32decode(secret + "=" * (-len(secret) % 8))
    mac = hmac.digest(key, struct.pack(">Q", step), hashlib.sha1)
    value = struct.unpack_from(">I", mac, mac[-1] & 15)[0] & 0x7fffffff
    return f"{value % 1000000:06d}"


def sessions(a, b, action):
    email = a.fx.new_user()["email"]
    credentials = {"email": email, "password": a.fx.password}
    if action == "revoke":
        setup = admin_action(a, email, "grant")
        _, pre = a.request("POST", "/api/auth/login", None, credentials, 200)
        _, seed = a.request("POST", "/api/auth/2fa/setup", None,
                            {"currentPassword": a.fx.password, "setupCode": setup}, 200, raw_token=pre["token"])
        step = int(time.time()) // 30
        a.request("POST", "/api/auth/2fa/enable", None, {"code": totp(seed["secret"], step)}, 204,
                  raw_token=pre["token"])
        time.sleep(max(0, (step + 1) * 30 - time.time() + 0.2))
        credentials["totpCode"] = totp(seed["secret"], step + 1)

    def login(api):
        jar = {}
        _, auth = api.request("POST", "/api/auth/login", None, credentials, 200, jar=jar)
        assert jar.get("busbooking-refresh"), "Login did not issue a refresh cookie"
        return auth["token"], jar

    tokens = [login(a)]
    if action != "revoke":
        tokens.append(login(b))
    # Prove a token issued by A works on B before testing revocation.
    old = tokens[0][1]
    rotated = old.copy()
    _, csrf = b.request("GET", "/api/auth/csrf", None, expected=200, jar=rotated)
    _, fresh = b.request("POST", "/api/auth/refresh", None, expected=200, jar=rotated, csrf=csrf["token"])
    assert rotated["busbooking-refresh"] != old["busbooking-refresh"]
    tokens[0] = (fresh["token"], rotated)
    path = "/api/admin/locations" if action == "revoke" else "/api/auth/me"
    for api in (a, b):
        for token, _ in tokens:
            api.request("GET", path, None, expected=200, raw_token=token)
    if action == "replay":
        # Reuse detection itself revokes all sessions. Keep it separate from logout.
        _, csrf = a.request("GET", "/api/auth/csrf", None, expected=200, jar=old)
        a.request("POST", "/api/auth/refresh", None, expected=401, jar=old, csrf=csrf["token"])
    elif action == "logout":
        b.request("POST", "/api/auth/logout", None, expected=204, raw_token=tokens[0][0])
    elif action == "password":
        b.request("PUT", "/api/users/me/password", None,
                  {"currentPassword": a.fx.password, "newPassword": "Changed" + a.fx.password},
                  204, raw_token=tokens[0][0])
    elif action == "reset":
        a.request("POST", "/api/auth/forgot-password", None, {"email": email}, 202)
        code = a.otp(email, find=reset_code)
        b.request("POST", "/api/auth/reset-password", None,
                  {"email": email, "code": code, "newPassword": "Reset" + a.fx.password}, 204)
    else:
        admin_action(b, email, "revoke")
    for api in (a, b):
        for token, cookies in tokens:
            api.request("GET", path, None, expected=401, raw_token=token)
            jar = cookies.copy()
            _, csrf = api.request("GET", "/api/auth/csrf", None, expected=200, jar=jar)
            api.request("POST", "/api/auth/refresh", None, expected=401, jar=jar, csrf=csrf["token"])
    print(f"{action}: {len(tokens)} session(s), access and refresh rejected on both JVMs PASS", flush=True)


def waiting_holds(observer, gate, *requests_in_flight):
    """Only select seat updates blocked by our own transaction in the private cluster."""
    deadline = time.monotonic() + 5
    while True:
        waiting = observer.execute("""
            SELECT pid FROM pg_stat_activity WHERE datname=current_database() AND usename=current_user
            AND %s=ANY(pg_blocking_pids(pid)) AND query ILIKE '%%UPDATE trips SET available_seats%%'
            """, (gate.info.backend_pid,)).fetchall()
        if len(waiting) == len(requests_in_flight):
            return [pid for pid, in waiting]
        if any(f.done() for f in requests_in_flight) or time.monotonic() >= deadline:
            raise AssertionError("All requests must reach the seat update before fault injection")
        time.sleep(0.002)


def disconnect_during_hold(api):
    """Exercise rollback after Hikari has discarded a connection during an UPDATE."""
    trip, _ = api.fx.new_trip(3)
    key = secrets.token_hex(16)
    with ThreadPoolExecutor(max_workers=1) as pool, api.rt.connect(autocommit=True) as observer:
        with api.rt.connect() as gate:
            gate.execute("SELECT id FROM trips WHERE id=%s FOR UPDATE", (trip,))
            pending = pool.submit(api.book, trip, key=key, expected=503, timeout=5)
            pid, = waiting_holds(observer, gate, pending)
            assert observer.execute("SELECT pg_terminate_backend(%s)", (pid,)).fetchone() == (True,)
            _, error = pending.result()
            assert error["error"] == "SERVICE_UNAVAILABLE"
        assert observer.execute("SELECT count(*) FROM booking_idempotency WHERE request_key=%s",
                                (key,)).fetchone() == (0,)
    assert api.counts(trip)[:3] == (3, 0, 0)
    _, created = api.book(trip, expected=201, key=key)
    api.check_hold_replay(trip, key, created)
    print("Connection lost during UPDATE: 503 Retry-After: 1, rollback and replay PASS", flush=True)


def instance_loss(victim, survivor):
    """Interrupt an uncommitted hold while the other JVM also has a write in flight."""
    previous, interrupted, ongoing = (victim.fx.new_trip(3)[0] for _ in range(3))
    saved, retry, live = (secrets.token_hex(16) for _ in range(3))
    _, acknowledged = victim.book(previous, key=saved, expected=201)
    survivor.request("GET", f"/api/trips/{ongoing}", None, expected=200)
    process = victim.rt.app
    peer = survivor.rt.app
    with ThreadPoolExecutor(max_workers=2) as pool, survivor.rt.connect(autocommit=True) as observer:
        # Gate two distinct rows, without changing the application's lock timeout.
        with survivor.rt.connect() as gate:
            gate.execute("SELECT id FROM trips WHERE id IN (%s,%s) FOR UPDATE", (interrupted, ongoing))
            lost = pool.submit(victim.book, interrupted, key=retry, timeout=5)
            kept = pool.submit(survivor.book, ongoing, key=live, expected=201, timeout=5)
            waiting = waiting_holds(observer, gate, lost, kept)
            assert process.poll() is None and not lost.done() and not kept.done()
            start = time.perf_counter()
            process.kill()
        _, concurrent = kept.result()
        elapsed = time.perf_counter() - start
        assert process.wait(timeout=10) != 0
        try:
            lost.result()
        except requests.ConnectionError:
            pass
        else:
            raise AssertionError("Expected a dropped connection on the killed JVM")
        # One PostgreSQL session must disappear and the other must finish its transaction.
        deadline = time.monotonic() + 5
        while observer.execute("SELECT count(*),count(xact_start) FROM pg_stat_activity "
                               "WHERE pid IN (%s,%s)", waiting).fetchone() != (1, 0):
            if time.monotonic() >= deadline:
                raise AssertionError("Outstanding database transaction after JVM loss")
            time.sleep(0.01)
        assert observer.execute("SELECT count(*) FROM booking_idempotency WHERE request_key=%s",
                                (retry,)).fetchone() == (0,)
    assert survivor.counts(interrupted)[:3] == (3, 0, 0)
    survivor.check_hold_replay(previous, saved, acknowledged)
    survivor.check_hold_replay(ongoing, live, concurrent)
    _, recovered = survivor.book(interrupted, key=retry, expected=201)
    survivor.check_hold_replay(interrupted, retry, recovered)
    survivor.book(ongoing, quantity=2, expected=201)
    _, error = survivor.book(ongoing, expected=409)
    assert error["error"] == "INSUFFICIENT_SEATS"
    assert survivor.counts(ongoing)[:3] == (0, 2, 3)
    assert survivor.fx.verify()["status"] == "PASS"

    restart = time.perf_counter()
    victim.rt.start_app()
    ready = time.perf_counter() - restart
    victim.check_hold_replay(interrupted, retry, recovered)
    victim.check_hold_replay(previous, saved, acknowledged)
    victim.book(previous, expected=201)
    for api in (victim, survivor):
        for trip, seats in ((previous, 1), (interrupted, 2), (ongoing, 0)):
            _, view = api.request("GET", f"/api/trips/{trip}", None, expected=200)
            assert view["availableSeats"] == seats
    assert peer.poll() is None and survivor.fx.verify()["status"] == "PASS"
    print(f"ASR-05.4 {victim.rt.root.name} killed, peer HTTP 201 after {elapsed*1000:.1f} ms, "
          f"restart to ready {ready:.2f} s, rollback, replay and reconciliation PASS", flush=True)


@contextmanager
def local_cluster(root, jar, pg, mailpit):
    config = {"runtime": {"port": port(), "pg_port": port(), "startup_timeout": 120},
              "fixture": {"users": 2, "capacity": 40, "trips": 1}}
    api = LocalApi(root / "a", jar, config)
    api.mail_binary = mailpit
    for number in (1025, 8025):
        api.free_port(number)
    data = root / "data"
    pw = root / "pw"
    pw.write_text(api.password, encoding="ascii")
    subprocess.run([pg / "initdb", "-D", data, "-A", "scram-sha-256", "-U", "postgres",
                    f"--pwfile={pw}", "--locale=C", "--locale-provider=icu", "--icu-locale=und",
                    "-E", "UTF8"], check=True, stdout=subprocess.DEVNULL)
    pw.unlink()
    ctl = [pg / "pg_ctl", "-D", data, "-w", "-s"]

    def start():
        options = f"-p {api.pg_port} -h 127.0.0.1"
        if os.name != "nt":
            options += f" -k '{root}'"
        subprocess.run([*ctl, "-l", root / "postgres.log", "-o", options, "start"], check=True)

    def stop():
        subprocess.run([*ctl, "-m", "fast", "stop"], check=True)

    start()
    try:
        with psycopg.connect(host="127.0.0.1", port=api.pg_port, dbname="postgres", user="postgres",
                             password=api.password, autocommit=True) as conn:
            print("PostgreSQL", conn.info.server_version, "JAR", digest(jar), flush=True)
            conn.execute(sql.SQL("CREATE ROLE {} LOGIN PASSWORD {}").format(
                sql.Identifier(api.role), sql.Literal(api.password)))
            conn.execute(sql.SQL("CREATE DATABASE {} OWNER {}").format(
                sql.Identifier(api.db), sql.Identifier(api.role)))
        api.start_mail()
        yield api, stop, start
    finally:
        api.stop(api.app)
        api.stop(api.mail)
        if (data / "postmaster.pid").exists():
            stop()


def run(root, jar, pg, mailpit, instance_loss_only=False):
    with local_cluster(root, jar, pg, mailpit) as (api, stop, start):
        api.start_app()
        fx = Fixtures(api)
        fx.prepare(snapshot=False)
        a = Acceptance(api, fx)
        if not instance_loss_only:
            durability(a, stop, start)
            for _ in range(3):
                disconnect_during_hold(a)
        peer = copy(api)
        peer.app = None
        peer.app_port = port()
        peer.url = f"http://127.0.0.1:{peer.app_port}"
        peer.root = peer.logs = root / "b"
        peer.root.mkdir()
        try:
            peer.start_app()
            b = Acceptance(peer, fx)
            if not instance_loss_only:
                for action in ("logout", "password", "reset", "replay", "revoke"):
                    sessions(a, b, action)
            for victim, survivor in ((a, b), (b, a), (a, b)):
                instance_loss(victim, survivor)
        finally:
            peer.stop(peer.app)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jar", type=Path)
    parser.add_argument("--pg-bin", required=True, type=Path)
    parser.add_argument("--mailpit", required=True, type=Path)
    parser.add_argument("--instance-loss-only", action="store_true", help="Only exercise ASR-05.4")
    args = parser.parse_args()
    if not __debug__:
        parser.error("Assertions must be enabled")
    with tempfile.TemporaryDirectory(prefix="busbooking-asr-") as tmp:
        run(Path(tmp), args.jar.resolve(strict=True), args.pg_bin.resolve(strict=True),
            args.mailpit.resolve(strict=True), args.instance_loss_only)
