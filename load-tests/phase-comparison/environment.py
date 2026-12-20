"""Create disposable local databases and run the unmodified application JARs."""

import asyncio
import base64
from contextlib import asynccontextmanager, contextmanager
from dataclasses import dataclass
from datetime import datetime, time, timedelta, timezone
import os
import secrets
import socket
import subprocess
from time import monotonic
from zoneinfo import ZoneInfo

import aiohttp
import psycopg
from psycopg import sql
import psutil


CAPACITY = 40
PRICE = 150000
ROUTES = 100
LOCATION_COUNT = ROUTES + 1
JVM_ARGS = ("-Duser.timezone=Asia/Ho_Chi_Minh", "-Xmx512m")
VIETNAM = ZoneInfo("Asia/Ho_Chi_Minh")


@contextmanager
def database(pg_port, pg_user, template="template0"):
    params = dict(host="127.0.0.1", port=pg_port, user=pg_user,
                  password=os.environ["PGPASSWORD"], dbname="postgres", connect_timeout=5)
    name = "bb_phase_comparison_" + secrets.token_hex(8)
    with psycopg.connect(**params, autocommit=True) as admin:
        admin.execute(sql.SQL("CREATE DATABASE {} TEMPLATE {}").format(sql.Identifier(name), sql.Identifier(template)))
        try:
            yield {**params, "dbname": name}, admin.info.server_version
        finally:
            admin.execute(sql.SQL("DROP DATABASE {} WITH (FORCE)").format(sql.Identifier(name)))


@asynccontextmanager
async def backend(jar, db, key, log, startup_seconds, server_cpus, *, phase,
                  management_port=0, catalogue_ttl=None, login_limit=None):
    # Phase 1 predates Actuator. Phase 2 serves locations while its ApplicationRunners
    # are still warming up, so never use that endpoint as a fallback for Phase 2.
    probe = {"phase1": "/api/locations", "phase2": "/readyz"}[phase]
    with socket.socket() as reservation:
        reservation.bind(("127.0.0.1", 0))
        port = reservation.getsockname()[1]
    url = f"http://127.0.0.1:{port}"
    prefixes = ("SPRING_", "SERVER_", "DB_", "TEST_DB_", "JWT_", "EMAIL_", "OTP_", "SMTP_", "AUTH_",
                "BOOKING_", "MANAGEMENT_", "BOOTSTRAP_", "AUDIT_", "DISCOVERY_", "CATALOGUE_", "IDENTITY_",
                "JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS", "PGPASSWORD")
    env = {k: v for k, v in os.environ.items() if not k.startswith(prefixes)}
    env.update(SPRING_PROFILES_ACTIVE="dev", SPRING_FLYWAY_LOCATIONS="classpath:db/migration",
               SERVER_ADDRESS="127.0.0.1", SERVER_PORT=str(port), MANAGEMENT_SERVER_PORT=str(management_port),
               DB_URL=f"jdbc:postgresql://127.0.0.1:{db['port']}/{db['dbname']}", DB_USERNAME=db["user"],
               DB_PASSWORD=db["password"], JWT_SECRET=key,
               EMAIL_OTP_SECRET=base64.b64encode(secrets.token_bytes(32)).decode(),
               OTP_OUTBOX_SECRET=base64.b64encode(secrets.token_bytes(32)).decode())
    if catalogue_ttl is not None:
        env["CATALOGUE_SNAPSHOT_TTL"] = catalogue_ttl
    if login_limit is not None:
        env["AUTH_RATE_LOGIN_LIMIT"] = str(login_limit)
    with log.open("wb") as output:
        app = subprocess.Popen(["java", *JVM_ARGS, "-jar", str(jar)], env=env,
                               cwd=log.resolve().parent, stdout=output, stderr=subprocess.STDOUT)
        try:
            if server_cpus:
                psutil.Process(app.pid).cpu_affinity(server_cpus)
            deadline = monotonic() + startup_seconds
            async with aiohttp.ClientSession(timeout=aiohttp.ClientTimeout(total=1)) as client:
                while monotonic() < deadline:
                    if app.poll() is not None:
                        raise RuntimeError(f"Backend exited during startup. See {log}.")
                    try:
                        async with client.get(url + probe, allow_redirects=False) as response:
                            if response.status == 200:
                                if phase == "phase1":
                                    await response.read()
                                    break
                                if (await response.json()).get("status") == "UP":
                                    break
                    except (aiohttp.ClientError, TimeoutError):
                        pass
                    await asyncio.sleep(0.25)
                else:
                    raise RuntimeError(f"Backend did not become ready at {probe}. See {log}.")
            yield url
        finally:
            if app.poll() is None:
                app.terminate()
                try:
                    app.wait(timeout=10)
                except subprocess.TimeoutExpired:
                    app.kill()
                    app.wait(timeout=10)


@dataclass(frozen=True)
class Trip:
    id: int
    origin: int
    destination: int
    departure: datetime

    @property
    def date(self):
        return self.departure.date().isoformat()


def storage_start(first_day, phase):
    midnight = datetime.combine(first_day, time(), tzinfo=VIETNAM)
    # Phase 1 Hibernate stores UTC in timestamp columns. Phase 2 stores local wall time.
    zone = timezone.utc if phase == "phase1" else VIETNAM
    return midnight.astimezone(zone).replace(tzinfo=None)


def seed(db, users, trips, first_day, phase):
    with psycopg.connect(**db) as conn:
        principals = [row[0] for row in conn.execute("""
            INSERT INTO users(full_name,email,password,phone,role_id,status,email_verified)
            SELECT 'Benchmark User '||g,'benchmark-'||g||'@example.test','unused-fixture-password',
                   '0901234567',(SELECT id FROM roles WHERE name='USER'),'ACTIVE',true
            FROM generate_series(1,%s) AS g RETURNING id
        """, (users,))]
        locations = [row[0] for row in conn.execute("""
            INSERT INTO locations(name,province,address)
            SELECT 'Benchmark Station '||g,'Benchmark Province','Benchmark Address '||g
            FROM generate_series(1,%s) AS g RETURNING id
        """, (LOCATION_COUNT,))]
        operator = conn.execute("""
            INSERT INTO bus_operators(name,address,phone,email,status)
            VALUES('Benchmark Operator','Benchmark Address','0901234567','operator@example.test','ACTIVE') RETURNING id
        """).fetchone()[0]
        routes = [conn.execute("""
            INSERT INTO routes(origin_id,destination_id,estimated_duration_minutes,status)
            VALUES(%s,%s,120,'ACTIVE') RETURNING id
        """, (origin, destination)).fetchone()[0] for origin, destination in zip(locations, locations[1:])]
        vehicles = [row[0] for row in conn.execute("""
            INSERT INTO vehicles(operator_id,license_plate,vehicle_type,seat_capacity,status)
            SELECT %s,'PC-'||g,'BUS',%s,'ACTIVE' FROM generate_series(1,%s) AS g RETURNING id
        """, (operator, CAPACITY, ROUTES))]
        # Phase 1 derives capacity from the assigned vehicle.
        capacity_column, capacity_value = (",seat_capacity", f",{CAPACITY}") if phase == "phase2" else ("", "")
        inserted = conn.execute(f"""
            INSERT INTO trips(route_id,vehicle_id,departure_time,arrival_time,price,available_seats,status{capacity_column})
            SELECT route_ids[route_index],vehicle_ids[route_index],departure,departure+interval '2 hours',
                   %s,%s,'SCHEDULED'{capacity_value}
            FROM (SELECT %s::bigint[] AS route_ids,%s::bigint[] AS vehicle_ids,
                         1+(g-1)%%{ROUTES} AS route_index,
                         %s::timestamp+((g-1)/{ROUTES})*interval '4 hours' AS departure
                  FROM generate_series(1,%s) AS g) AS fixture
            RETURNING id,route_id
        """, (PRICE, CAPACITY, routes, vehicles, storage_start(first_day, phase), trips)).fetchall()
        conn.execute("ANALYZE")
    endpoints = dict(zip(routes, zip(locations, locations[1:])))
    start = datetime.combine(first_day, time())
    # The expected API schedule is independent of how the database stores it.
    return sorted(principals), [
        Trip(trip, *endpoints[route], start + timedelta(hours=4 * (index // ROUTES)))
        for index, (trip, route) in enumerate(sorted(inserted))
    ]


def reconcile(db, acknowledgements, phase, expected_trips):
    capacity = {"phase1": "v.seat_capacity", "phase2": "t.seat_capacity"}[phase]
    with psycopg.connect(**db) as conn:
        rows = conn.execute("SELECT id,user_id,trip_id,quantity,total_amount,status FROM bookings").fetchall()
        actual_trips = {row[0] for row in conn.execute("SELECT id FROM trips").fetchall()}
        key_mismatches = None
        if phase == "phase2":
            bindings = set(conn.execute("""
                SELECT booking_id,user_id,request_key FROM booking_idempotency
                WHERE booking_id IS NOT NULL
            """).fetchall())
            expected = {(booking, user, key) for booking, user, _, key in acknowledgements}
            key_mismatches = len(expected.symmetric_difference(bindings))
        seats = conn.execute(f"""
            SELECT t.id FROM trips t LEFT JOIN vehicles v ON v.id=t.vehicle_id
            LEFT JOIN (SELECT trip_id,sum(quantity) AS used FROM bookings
                       WHERE status IN ('CONFIRMED','HELD') GROUP BY trip_id) b ON b.trip_id=t.id
            WHERE v.seat_capacity IS DISTINCT FROM %s OR {capacity} IS DISTINCT FROM %s
               OR t.available_seats < 0
               OR t.available_seats + coalesce(b.used,0) IS DISTINCT FROM {capacity}
        """, (CAPACITY, CAPACITY)).fetchall()
    confirmed = {row[0]: row[1:3] for row in rows if row[3:] == (1, PRICE, "CONFIRMED")}
    ack = {booking: (user, trip) for booking, user, trip, _ in acknowledgements}
    missing_or_wrong_owner = sum(confirmed.get(booking) != identity for booking, identity in ack.items())
    unacknowledged = len(confirmed.keys() - ack.keys())
    unexpected_rows = len(rows) - len(confirmed)
    passed = not (missing_or_wrong_owner or unacknowledged or unexpected_rows or seats or key_mismatches
                  or actual_trips != expected_trips
                  or len(ack) != len(acknowledgements))
    return dict(passed=passed, capacity_source=capacity, persisted=len(rows), acknowledged=len(acknowledgements),
                missing_trips=len(expected_trips - actual_trips), unexpected_trips=len(actual_trips - expected_trips),
                idempotency_mismatches=key_mismatches,
                missing_or_wrong_owner=missing_or_wrong_owner, unacknowledged_confirmed=unacknowledged,
                invalid_booking_rows=unexpected_rows, seat_violations=len(seats))
