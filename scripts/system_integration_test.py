"""Local-only end-to-end acceptance test, using real Gateway and optional broker outage.

Creates fresh synthetic test accounts and records in the existing integration DBs.
Never prints passwords, JWTs, or service keys. No database or volume is deleted.
"""
import argparse
import datetime as dt
import json
import pathlib
import secrets
import subprocess
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from decimal import Decimal, ROUND_HALF_UP

ROOT = pathlib.Path(__file__).resolve().parents[1]
BASE = "http://localhost:8080"
COMPOSE = ["docker", "compose", "--env-file", ".env.integration", "-f", "compose.yaml", "-p", "watway-integration"]


def require(condition, description):
    if not condition:
        raise AssertionError(description)


def call(path, method="GET", token=None, body=None, key=None):
    headers = {"Accept": "application/json", "X-Request-Id": str(uuid.uuid4())}
    if token:
        headers["Authorization"] = "Bearer " + token
    if body is not None:
        headers["Content-Type"] = "application/json"
    if key:
        headers["Idempotency-Key"] = key
    request = urllib.request.Request(
        BASE + path, headers=headers, method=method,
        data=json.dumps(body).encode("utf-8") if body is not None else None,
    )
    try:
        with urllib.request.urlopen(request, timeout=15) as response:
            status, raw = response.status, response.read()
    except urllib.error.HTTPError as error:
        with error:
            status, raw = error.code, error.read()
    try:
        result = json.loads(raw, parse_float=Decimal) if raw else None
    except (ValueError, UnicodeError):
        result = None
    return status, result


def expect(response, statuses, description):
    status, body = response
    if isinstance(statuses, int):
        statuses = (statuses,)
    if status not in statuses:
        code = body.get("code", "") if isinstance(body, dict) else ""
        raise AssertionError(f"{description}: HTTP {status}, expected {statuses}, {code}")
    return body


def poll(path, token, target, pending, timeout=90):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        status, data = call(path, token=token)
        if target(status, data):
            return data
        require(pending(status, data), f"Unexpected polling state at {path}: HTTP {status}")
        time.sleep(2)
    raise AssertionError(f"Timed out at {path}")


def compose(*args):
    return subprocess.run(COMPOSE + list(args), cwd=ROOT, text=True,
                          stdout=subprocess.PIPE, check=True, timeout=90).stdout.strip()


def sql(service, user, database, statement):
    return compose("exec", "-T", service, "psql", "-X", "-v", "ON_ERROR_STOP=1",
                   "-U", user, "-d", database, "-At", "-c", statement)


def new_user():
    body = {"email": f"watway-test-{uuid.uuid4().hex}@example.invalid",
            "password": secrets.token_urlsafe(24)}
    account = expect(call("/api/auth/register", "POST", body=body), 201, "register")
    login = expect(call("/api/auth/login", "POST", body=body), 200, "login")
    token = login["accessToken"]
    me = expect(call("/api/auth/me", token=token), 200, "me")
    require(me["id"] == account["id"] and me["email"] == body["email"], "Wrong authenticated user")
    return token


def iso(value):
    return value.isoformat().replace("+00:00", "Z")


def run(broker_outage):
    require((ROOT / ".env.integration").is_file(), "Run scripts/init-integration.ps1 first")
    services = set(compose("ps", "--status", "running", "--services").splitlines())
    required = {"api-gateway", "station-service", "reservation-service", "charging-service",
                "billing-service", "rabbitmq", "auth-db", "station-db", "reservation-db",
                "charging-db", "billing-db"}
    require(required.issubset(services), "All 11 integration services must be running")
    require(expect(call("/actuator/health"), 200, "Gateway health")["status"] == "UP", "Gateway not UP")
    expect(call("/api/reservations/me"), 401, "Unauthenticated reservation API")
    expect(call("/api/reservations/1/start", "PATCH"), 403, "Internal reservation route")
    expect(call("/internal/charging-points/101"), 403, "Internal Station route")
    print("PASS: Gateway health, public/private route boundaries")
    token, other = new_user(), new_user()
    print("PASS: registration, login, authenticated identity")

    stations = expect(call("/api/stations"), 200, "station listing")
    require(isinstance(stations, list) and stations, "Station list must be nonempty")
    start = dt.datetime.now(dt.timezone.utc).replace(microsecond=0) + dt.timedelta(seconds=30)
    end = start + dt.timedelta(minutes=15)
    slot = None
    for station in stations:
        for point in station["chargingPoints"]:
            if not point["available"]:
                continue
            candidate = {"chargingPointId": point["id"], "startTime": iso(start), "endTime": iso(end)}
            availability = expect(call("/api/reservations/availability?" + urllib.parse.urlencode(candidate),
                                       token=token), 200, "availability")
            if availability["available"]:
                slot = candidate
                break
        if slot:
            break
    require(slot is not None, "No free point; stop active demo sessions or wait for slots to expire")
    key = str(uuid.uuid4())
    created = expect(call("/api/reservations", "POST", token, slot, key), 201, "Reservation create")
    rid = int(created["id"])
    reservation = f"/api/reservations/{rid}"
    session_path = None
    broker_stopped = False
    try:
        require(created["status"] == "CONFIRMED", "Reservation not confirmed")
        replay = expect(call("/api/reservations", "POST", token, slot, key), 201, "Reservation replay")
        require(replay["id"] == rid, "Reservation duplicated on replay")
        overlap = expect(call("/api/reservations", "POST", other, slot, str(uuid.uuid4())), 409, "Overlap")
        require(overlap["code"] == "RESERVATION_OVERLAP", "Unexpected overlap reason")
        expect(call(reservation, token=other), 403, "Foreign reservation")
        print(f"PASS: reservation #{rid}, overlap 409, ownership 403, idempotent create")
        time.sleep(max(0, (start - dt.datetime.now(dt.timezone.utc)).total_seconds() + 1))
        charging_key = str(uuid.uuid4())
        body = {"reservationId": rid}
        session = expect(call("/api/charging-sessions/start", "POST", token, body, charging_key),
                         (201, 202), "Charging start")
        sid = int(session["id"])
        session_path = f"/api/charging-sessions/{sid}"
        bill_path = f"/api/bills/by-session/{sid}"
        poll(session_path, token, lambda s, d: s == 200 and d["status"] == "ACTIVE",
             lambda s, d: s == 200 and d["status"] == "STARTING")
        require(expect(call(reservation, token=token), 200, "Reservation in use")["status"] == "IN_USE",
                "Reservation not in use")
        replay = expect(call("/api/charging-sessions/start", "POST", token, body, charging_key),
                        201, "Charging replay")
        require(replay["id"] == sid, "Session duplicated on replay")
        print(f"PASS: charging session #{sid} ACTIVE and reservation IN_USE")

        if broker_outage:
            broker_stopped = True
            compose("stop", "rabbitmq")
            print("TEST: temporarily stopped only the integration RabbitMQ")
        time.sleep(3)
        stop_key = str(uuid.uuid4())
        expect(call(session_path + "/stop", "PATCH", token, key=stop_key), (200, 202), "Stop session")
        stopped = poll(session_path, token, lambda s, d: s == 200 and d["status"] == "COMPLETED",
                       lambda s, d: s == 200 and d["status"] == "STOPPING")
        require(expect(call(reservation, token=token), 200, "Completed reservation")["status"] == "COMPLETED",
                "Reservation not completed")
        print("PASS: session and reservation COMPLETED")
        if broker_outage:
            expect(call(bill_path, token=token), 404, "Bill while broker offline")
            state = sql("charging-db", "watway_charging", "charging_db",
                        f"SELECT status FROM outbox_events WHERE session_id={sid};")
            require(state == "PENDING", f"Expected pending outbox, got {state}")
            print("PASS: broker outage retains pending outbox; bill not yet present")
            compose("start", "rabbitmq")
            broker_stopped = False
            print("TEST: RabbitMQ restarted")
        bill = poll(bill_path, token, lambda s, d: s == 200, lambda s, d: s in (404, 503), timeout=120)
        calculated = (Decimal(stopped["energyKwh"]) * Decimal(stopped["pricePerKwh"])).quantize(
            Decimal("0.01"), rounding=ROUND_HALF_UP)
        require(Decimal(bill["amount"]) == calculated and bill["currency"] == stopped["currency"],
                "Bill amount or currency mismatch")
        require(bill["status"] == "UNPAID", "New bill must be unpaid")
        bid = int(bill["id"])
        pay = f"/api/bills/{bid}/pay"
        expect(call(f"/api/bills/{bid}", token=other), 403, "Foreign bill")
        pay_key = str(uuid.uuid4())
        paid = expect(call(pay, "POST", token, key=pay_key), 200, "Payment")
        repeated = expect(call(pay, "POST", token, key=pay_key), 200, "Payment replay")
        require(paid["status"] == "PAID" and repeated == paid, "Payment replay mismatch")
        count = sql("billing-db", "watway_billing", "billing_db", f"SELECT count(*) FROM payments WHERE bill_id={bid};")
        require(count == "1", "Duplicate payment row")
        deadline = time.monotonic() + 20
        while True:
            event = sql("charging-db", "watway_charging", "charging_db",
                        f"SELECT event_id FROM outbox_events WHERE session_id={sid} AND status='PUBLISHED';")
            processed = sql("billing-db", "watway_billing", "billing_db",
                            f"SELECT event_id FROM processed_events WHERE session_id={sid};")
            if event and event == processed:
                break
            require(time.monotonic() < deadline, "Outbox and consumed event do not match")
            time.sleep(1)
        print(f"PASS: bill #{bid}, exact amount {calculated} {bill['currency']}, PAID, one payment, same event ID")
        print("PASS: LOCAL END-TO-END" + (" AND RABBITMQ RECOVERY" if broker_outage else ""))
    finally:
        if broker_stopped:
            compose("start", "rabbitmq")
        # On partial failure, release this test's slot where the current state allows it.
        # Never delete or change another user's data.
        try:
            current = expect(call(reservation, token=token), 200, "Cleanup state")
            if current["status"] == "CONFIRMED":
                call(reservation + "/cancel", "PATCH", token)
            elif current["status"] == "IN_USE" and session_path:
                call(session_path + "/stop", "PATCH", token, key=str(uuid.uuid4()))
        except Exception:
            print("NOTE: inspect the fresh test reservation if cleanup could not finish.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--broker-outage", action="store_true",
                        help="Temporarily stop only watway-integration RabbitMQ and verify recovery.")
    run(parser.parse_args().broker_outage)
