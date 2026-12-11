"""Run the charging-to-payment flow against a local Gateway and a valid reservation."""
import concurrent.futures
import json
import os
import time
import urllib.error
import urllib.request
import uuid
from decimal import Decimal, ROUND_HALF_UP
from urllib.parse import urlsplit


def main():
    base = os.getenv("COMP301_TEST_API", "http://localhost:8080").rstrip("/")
    if urlsplit(base).hostname not in {"localhost", "127.0.0.1", "::1"}:
        raise ValueError("Set COMP301_TEST_API to a local Gateway.")
    token = os.environ["COMP301_TEST_JWT"]
    reservation_id = int(os.environ["COMP301_TEST_RESERVATION_ID"])

    def call(path, method="GET", body=None, key=None):
        headers = {"Authorization": "Bearer " + token, "Accept": "application/json"}
        if body is not None:
            headers["Content-Type"] = "application/json"
        if key is not None:
            headers["Idempotency-Key"] = key
        req = urllib.request.Request(
            base + path, headers=headers, method=method,
            data=json.dumps(body).encode() if body is not None else None,
        )
        try:
            with urllib.request.urlopen(req, timeout=10) as res:
                return res.status, json.load(res, parse_float=Decimal)
        except urllib.error.HTTPError as error:
            with error:
                return error.code, json.load(error, parse_float=Decimal)

    def poll(path, pending, terminal):
        for _ in range(20):
            status, body = call(path)
            if terminal(status, body):
                return body
            if not pending(status, body):
                raise AssertionError(f"Unexpected response: {status}, {body}")
            time.sleep(2)
        raise AssertionError(f"Timed out waiting for {path}")

    start_key = str(uuid.uuid4())
    start_body = {"reservationId": reservation_id}
    status, session = call("/api/charging-sessions/start", "POST", start_body, start_key)
    assert status in (201, 202), (status, session)
    session_path = f"/api/charging-sessions/{session['id']}"
    poll(session_path, lambda s, r: s == 200 and r["status"] == "STARTING",
         lambda s, r: s == 200 and r["status"] == "ACTIVE")
    replay = call("/api/charging-sessions/start", "POST", start_body, start_key)
    assert replay[0] == 201 and replay[1]["id"] == session["id"], replay

    stop_key = str(uuid.uuid4())
    status, stopped = call(session_path + "/stop", "PATCH", key=stop_key)
    assert status in (200, 202), (status, stopped)
    stopped = poll(session_path, lambda s, r: s == 200 and r["status"] == "STOPPING",
                   lambda s, r: s == 200 and r["status"] == "COMPLETED")
    bill = poll(f"/api/bills/by-session/{session['id']}", lambda s, r: s == 404, lambda s, r: s == 200)
    expected = (Decimal(stopped["energyKwh"]) * Decimal(stopped["pricePerKwh"])).quantize(
        Decimal("0.01"), rounding=ROUND_HALF_UP
    )
    assert bill["amount"] == expected and bill["currency"] == stopped["currency"], bill

    pay_path = f"/api/bills/{bill['id']}/pay"
    pay_key = str(uuid.uuid4())
    with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
        paid = list(pool.map(lambda key: call(pay_path, "POST", key=key), [pay_key, str(uuid.uuid4())]))
    assert paid[0][0] == 200 and paid[0][1]["status"] == "PAID" and paid[0][1]["paidAt"], paid
    assert paid[0] == paid[1] == call(pay_path, "POST", key=pay_key), paid
    print("Charging completion, billing, and concurrent payment replay passed.")


if __name__ == "__main__":
    main()
