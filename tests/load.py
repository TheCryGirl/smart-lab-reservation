"""Loopback-only benchmark for the labdb teaching fixture. No third-party Python dependencies."""
import argparse
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
import csv
from datetime import datetime, timedelta, timezone
import gzip
import hashlib
from http.client import HTTPConnection, HTTPException
import json
import math
import os
from pathlib import Path
import platform
import shutil
import subprocess
import sys
from threading import Barrier
from time import perf_counter, sleep
from urllib.parse import urlencode

TZ = timezone(timedelta(hours=8))
HOST = "127.0.0.1"
API_PORT = 18086
DB_PORT = 33186
TODAY = datetime.now(TZ).date()
FIRST, LAST = TODAY + timedelta(days=13), TODAY + timedelta(days=26)
URLS = {
    "search": "/search?" + urlencode({"q": "防静电腕带"}),
    "week": "/week?lab_id=1&device_id=1&start=" + str(TODAY + timedelta(days=1)),
    "mine": "/bookings",
    "create": "/bookings",
    "race": "/bookings",
}


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def now():
    return datetime.now(TZ).isoformat(timespec="seconds")


def sql(statement):
    """Credentials and statements never appear in the process command line."""
    mysql = shutil.which("mysql.exe") or shutil.which("mysql")
    require(mysql and os.environ.get("LAB_DB_PASSWORD"), "Need mysql client and LAB_DB_PASSWORD")
    args = [mysql, "--no-defaults", "--protocol=TCP", "--host=" + HOST, f"--port={DB_PORT}",
            "--user=lab", "--database=labdb", "--connect-timeout=6",
            "--default-character-set=utf8mb4", "--batch", "--raw", "--skip-column-names"]
    env = dict(os.environ, MYSQL_PWD=os.environ["LAB_DB_PASSWORD"])
    result = subprocess.run(args, input=statement.encode(), capture_output=True, env=env, timeout=40)
    require(result.returncode == 0, result.stderr.decode("utf-8", "replace")[:500])
    return [line.split("\t") for line in result.stdout.decode("utf-8").splitlines()]


def fingerprint():
    # Only the digest is published. Auto-increment positions are deliberately never reset.
    rows = sql("""
        START TRANSACTION WITH CONSISTENT SNAPSHOT;
        SELECT id,user_id,lab_id,device_id,day,start_slot,end_slot,status,version FROM booking ORDER BY id;
        SELECT id,booking_id,version,kind FROM booking_event ORDER BY id;
        SELECT id,event_id,user_id,read_at FROM inbox ORDER BY id;
        SELECT id,lab_id,course_id,day,start_slot,end_slot FROM schedule ORDER BY id;
        SELECT id,lab_id,device_id,day,slot,is_open FROM availability ORDER BY id;
        SELECT id,code,name FROM lab ORDER BY id;
        SELECT id,lab_id,code,name FROM device ORDER BY id;
        SELECT id,lab_id,type,title,content FROM material ORDER BY id;
        COMMIT;
    """)
    return hashlib.sha256(json.dumps(rows).encode()).hexdigest()


def check_demo():
    version, port, schema, user, today, users, devices = sql("""
        SELECT VERSION(), @@port, DATABASE(), SUBSTRING_INDEX(CURRENT_USER(),'@',1), CURDATE(),
          (SELECT COUNT(*) FROM account WHERE id BETWEEN 1 AND 200
             AND username=CONCAT('S',LPAD(id,3,'0')) AND role='STUDENT' AND enabled=1 AND can_book=1),
          (SELECT COUNT(*) FROM device WHERE id BETWEEN 1 AND 18
             AND code=CONCAT('D',LPAD(id,2,'0')) AND lab_id=1+FLOOR((id-1)/6))
    """)[0]
    require([port, schema, user, today, users, devices] ==
            [str(DB_PORT), "labdb", "lab", str(TODAY), "200", "18"],
            "Refusing to run outside the matching local demonstration database and teaching date")
    return version


def choose_slots(amount=100):
    """Find distinct open room periods. Never repurpose existing user records."""
    blocked = set()
    rows = sql(f"""
        SELECT lab_id,day,start_slot,end_slot FROM booking
            WHERE status='ACTIVE' AND day BETWEEN '{FIRST}' AND '{LAST}'
        UNION ALL SELECT lab_id,day,start_slot,end_slot FROM schedule
            WHERE day BETWEEN '{FIRST}' AND '{LAST}'
        UNION ALL SELECT lab_id,day,slot,slot FROM availability
            WHERE is_open=0 AND day BETWEEN '{FIRST}' AND '{LAST}'
    """)
    for lab, day, start, end in rows:
        for slot in range(int(start), int(end) + 1):
            blocked.add((int(lab), day, slot))
    choices = []
    for slot in range(1, 11):
        for offset in range(14):
            day = str(FIRST + timedelta(days=offset))
            for room in (1, 2, 3):
                device = 6 * (room - 1) + (offset + slot - 1) % 6 + 1
                if (room, day, slot) not in blocked:
                    choices.append(dict(lab_id=room, device_id=device, day=day, start_slot=slot, end_slot=slot))
    require(len(choices) >= amount, f"Need at least {amount} free future periods in the demo fixture")
    return choices[:amount]


class Session:
    """Each worker has an independent login, cookie and HTTP connection. No proxies or redirects."""

    def __init__(self, uid):
        self.uid = uid
        self.http = HTTPConnection(HOST, API_PORT, timeout=30)
        self.cookie = ""
        self.expected_ids = set()

    def request(self, path, payload=None):
        headers = {"Accept": "application/json"}
        if self.cookie:
            headers["Cookie"] = self.cookie
        if payload is not None:
            headers["Content-Type"] = "application/json"
        start = perf_counter()
        try:
            self.http.request("POST" if payload is not None else "GET", "/api" + path, payload, headers)
            response = self.http.getresponse()
            data = response.read()
            ms = (perf_counter() - start) * 1000
            if response.getheader("Set-Cookie"):
                self.cookie = response.getheader("Set-Cookie").split(";", 1)[0]
            return ms, response.status, json.loads(data)
        except (HTTPException, OSError, ValueError) as e:
            self.http.close()
            ms = (perf_counter() - start) * 1000
            sleep(0.05)
            return ms, 0, {"issue": type(e).__name__}

    def login(self):
        username = f"S{self.uid:03d}"
        payload = json.dumps({"username": username, "password": "Demo@12345"}).encode()
        _, status, data = self.request("/auth/login", payload)
        require(status == 200 and self.cookie and data["id"] == self.uid and data["username"] == username
                and data["role"] == "STUDENT", "Fixture login failed for " + username)
        self.http.close()

    def logout(self):
        try:
            if self.cookie:
                self.request("/auth/logout", b"{}")
        finally:
            self.http.close()

    def sample(self, name, payload):
        ms, code, data = self.request(URLS[name], payload)
        verdict = "error"
        booking_id = 0
        if code == 200 and isinstance(data, list):
            if name == "search" and any(item.get("type") == "MANUAL"
                                         and "防静电腕带" in item.get("snippet", "") for item in data):
                verdict = "ok"
            elif name == "week" and len(data) == 70 and data[0].get("slot") == 1 and data[-1].get("slot") == 10:
                verdict = "ok"
            elif (name == "mine" and all(row.get("user_id") == self.uid for row in data)
                  and len(data) == len(self.expected_ids) and {r.get("id") for r in data} == self.expected_ids):
                verdict = "ok"
        elif name in ("create", "race") and isinstance(data, dict):
            if code in (200, 201) and type(data.get("id")) is int and data["id"] > 0:
                verdict, booking_id = "ok", data["id"]
            elif name == "race" and code == 409 and "设备已预约" in data.get("message", ""):
                verdict = "expected_conflict"
        return self.uid, round(ms, 5), code, verdict, booking_id


def run_group(sessions, name, *, seconds=0, slots=None):
    """Closed-loop queries or a single simultaneous write per worker. Setup and SQL are untimed."""
    started = []
    ready = Barrier(len(sessions), action=lambda: started.append(perf_counter()), timeout=45)

    def worker(session):
        payload = json.dumps(slots[session.uid - 1]).encode() if slots else None
        session.http.close()
        ready.wait()
        end = started[0] + seconds
        rows = []
        while True:
            rows.append(session.sample(name, payload))
            if not seconds or perf_counter() >= end:
                return rows, perf_counter()

    with ThreadPoolExecutor(max_workers=len(sessions)) as pool:
        outcomes = list(pool.map(worker, sessions))
    duration = max(stop for _, stop in outcomes) - started[0]
    return [row for batch, _ in outcomes for row in batch], duration


def summarize(stage, name, clients, rows, duration):
    require(rows and duration > 0, "No measured requests")
    times = sorted(row[1] for row in rows)
    counts = Counter(row[3] for row in rows)
    n = len(times)
    return {
        "stage": stage, "case": name, "concurrency": clients,
        "samples": n, "ok": counts["ok"], "conflicts": counts["expected_conflict"],
        "errors": counts["error"], "error_pct": round(100 * counts["error"] / n, 5),
        "avg_ms": round(sum(times) / n, 3), "p90_ms": round(times[math.ceil(.9 * n) - 1], 3),
        "tps": round(n / duration, 3), "elapsed_s": round(duration, 5),
    }

def verify_and_restore(name, sessions, slots, rows, duration, high_water, round_no, snapshot):
    """Only delete IDs returned to these sessions and still matching the complete immutable test tuple."""
    received = {}
    for uid, _, _, verdict, bid in rows:
        if verdict != "ok":
            continue
        require(bid > high_water and bid not in received, "Unrecognized booking id, automatic cleanup refused")
        s = slots[uid - 1]
        received[bid] = (uid, s["lab_id"], s["device_id"], s["day"], s["start_slot"])
    ids = ",".join(map(str, received)) or "0"
    # Check the entire target set, not just successful HTTP responses (also catches double commits).
    locations = set((s["lab_id"], s["device_id"], s["day"], s["start_slot"]) for s in slots)
    where = " OR ".join(
        f"(lab_id={room} AND (device_id={device} OR device_id IS NULL) AND day='{day}' "
        f"AND start_slot<={slot} AND end_slot>={slot})"
        for room, device, day, slot in sorted(locations))
    sql_count = f"SELECT COUNT(*) FROM booking WHERE status='ACTIVE' AND ({where})"
    matches, bookings, events, inbox = map(int, sql(f"""
        SELECT ({sql_count}),
            (SELECT COUNT(*) FROM booking WHERE id IN ({ids})),
            (SELECT COUNT(*) FROM booking_event WHERE booking_id IN ({ids})),
            (SELECT COUNT(*) FROM inbox i JOIN booking_event e ON e.id=i.event_id
              JOIN booking b ON b.id=e.booking_id WHERE b.id IN ({ids}) AND b.user_id=i.user_id)
    """)[0])
    expected = 1 if name == "race" else len(sessions)
    counts = Counter(row[3] for row in rows)
    report = dict(case=name, concurrency=len(sessions), round=round_no, expected=expected,
                  returned_ids=sorted(received), target_active=matches, bookings=bookings,
                  events=events, inbox=inbox, expected_conflicts=counts["expected_conflict"],
                  failed_requests=counts["error"], elapsed_s=round(duration, 5),
                  count_sql=sql_count, snapshot_before=snapshot)
    if received:
        tuples = ",".join(f"({bid},{uid},{room},{device},'{day}',{slot},{slot})"
                          for bid, (uid, room, device, day, slot) in received.items())
        own = (f"b.id > {high_water} AND b.status='ACTIVE' AND b.version=1 AND "
               f"(b.id,b.user_id,b.lab_id,b.device_id,b.day,b.start_slot,b.end_slot) IN ({tuples})")
        # Lock exact matches and remove only this run's untouched dependency chain. A foreign
        # key or unexpected change stops the batch; disconnect rolls back the transaction.
        sql(f"""
            START TRANSACTION;
            SELECT b.id FROM booking b WHERE {own} FOR UPDATE;
            DELETE i FROM inbox i JOIN booking_event e ON i.event_id=e.id
             JOIN booking b ON b.id=e.booking_id
             WHERE {own} AND i.user_id=b.user_id AND i.read_at IS NULL AND e.kind='CREATED' AND e.version=1;
            DELETE e FROM booking_event e JOIN booking b ON b.id=e.booking_id
             WHERE {own} AND e.kind='CREATED' AND e.version=1;
            DELETE b FROM booking b WHERE {own};
            COMMIT;
        """)
    report["snapshot_after"] = fingerprint()
    report["passed"] = (report["snapshot_after"] == snapshot and counts["error"] == 0
                        and counts["expected_conflict"] == len(sessions) - expected
                        and len(received) == matches == bookings == events == inbox == expected)
    return report


def save_json(path, data):
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


class Results:
    def __init__(self, options, fixture):
        self.folder = options.out
        self.folder.mkdir(parents=True, exist_ok=True)
        for filename in ("raw.csv.gz", "results.json", "db-checks.json", "aggregate.csv"):
            require(not (self.folder / filename).exists(), "Output exists; please choose a new --out directory")
        self.data = dict(stage=options.stage, suite=options.suite, started=now(),
                         warmup_s=options.warmup, measurement_s=options.seconds, rounds=3,
                         fixture=fixture, platform=platform.platform(), processors=os.cpu_count(),
                         python=platform.python_version(), endpoints=URLS, metrics=[], warmups=[],
                         stage_source="operator-provided LAB_OPTIMIZED setting", completed=False)
        self.checks = []
        self.raw = gzip.open(self.folder / "raw.csv.gz", "xt", encoding="utf-8", newline="", compresslevel=2)
        self.csv = csv.writer(self.raw)
        self.csv.writerow(("case", "concurrency", "round", "session", "ms", "http", "outcome", "booking_id"))

    def samples(self, name, n, round_no, rows):
        self.csv.writerows((name, n, round_no, *row) for row in rows)
        self.raw.flush()

    def metric(self, name, n, rows, elapsed):
        line = summarize(self.data["stage"], name, n, rows, elapsed)
        self.data["metrics"].append(line)
        self.flush()
        print(json.dumps(line), flush=True)

    def flush(self):
        save_json(self.folder / "results.json", self.data)
        save_json(self.folder / "db-checks.json", self.checks)
        if self.data["metrics"]:
            with (self.folder / "aggregate.csv").open("w", newline="", encoding="utf-8") as stream:
                output = csv.DictWriter(stream, fieldnames=list(self.data["metrics"][0]))
                output.writeheader()
                output.writerows(self.data["metrics"])


def run_queries(options, sessions, results):
    for name in ("search", "week", "mine"):
        for n in (50, 100):
            if options.warmup:
                warm, elapsed = run_group(sessions[:n], name, seconds=options.warmup)
                results.samples(name, n, 0, warm)
                results.data["warmups"].append(summarize(options.stage, name, n, warm, elapsed))
            measured, elapsed = run_group(sessions[:n], name, seconds=options.seconds)
            results.samples(name, n, 1, measured)
            results.metric(name, n, measured, elapsed)


def run_writes(name, sessions, results, choices):
    racing = name == "race"
    snapshot = results.data["fixture"]["snapshot"]
    for n in ((50, 100, 200) if racing else (50, 100)):
        all_rows, total = [], 0.0
        slots = [choices[0]] * n if racing else choices[:n]
        for number in range(1, 2 if racing else 4):
            require(snapshot == fingerprint(), "Data changed during the run; no new requests sent")
            require(datetime.now(TZ).date() == TODAY, "Teaching date changed. Rerun with a fresh window")
            watermark = int(sql("SELECT COALESCE(MAX(id),0) FROM booking")[0][0])
            rows, duration = run_group(sessions[:n], name, slots=slots)
            results.samples(name, n, number, rows)
            all_rows.extend(rows)
            total += duration
            check = verify_and_restore(name, sessions[:n], slots, rows, duration, watermark, number, snapshot)
            results.checks.append(check)
            results.flush()
            require(check["snapshot_after"] == snapshot, "Snapshot changed. Stop and inspect db-checks.json")
        results.metric(name, n, all_rows, total)


def parse_args():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--stage", choices=("before", "after"), required=True,
                        help="Use before with LAB_OPTIMIZED=false, after with true. Restart the service first.")
    parser.add_argument("--out", type=Path, required=True, help="New directory for this run")
    parser.add_argument("--suite", choices=("all", "baseline", "race"), default="all")
    parser.add_argument("--warmup", type=int, default=10, help="Warmup seconds per query group")
    parser.add_argument("--seconds", type=int, default=60, help="Measurement seconds per query group")
    parser.add_argument("--confirm-local-labdb", action="store_true",
                        help="I confirm labdb is a dedicated, idle, local demonstration DB")
    options = parser.parse_args()
    if not options.confirm_local_labdb:
        parser.error("This test writes data. Supply --confirm-local-labdb only for the local disposable fixture")
    if not (0 <= options.warmup <= 120 and 1 <= options.seconds <= 120):
        parser.error("Warmup must be 0..120 and duration must be 1..120 seconds")
    if "LAB_OPTIMIZED" in os.environ:
        expected = "true" if options.stage == "after" else "false"
        if os.environ["LAB_OPTIMIZED"].strip().lower() != expected:
            parser.error("LAB_OPTIMIZED does not match --stage")
    return options


def main():
    options = parse_args()
    version = check_demo()
    choices = choose_slots()
    user_count = 100 if options.suite == "baseline" else 200
    sessions = [Session(i + 1) for i in range(user_count)]
    for uid, bid in sql(f"SELECT user_id,id FROM booking WHERE user_id BETWEEN 1 AND {user_count}"):
        sessions[int(uid) - 1].expected_ids.add(int(bid))
    fixture = dict(mysql=version, teaching_day=str(TODAY), snapshot=fingerprint(), accounts=user_count,
                   users_with_bookings=sum(bool(s.expected_ids) for s in sessions),
                   race_slot=choices[0], first=str(FIRST), last=str(LAST))
    results = Results(options, fixture)
    try:
        with ThreadPoolExecutor(max_workers=8) as pool:
            list(pool.map(Session.login, sessions))
        print(f"{len(sessions)} independent sessions, stage={options.stage}, output={options.out}", flush=True)
        if options.suite != "race":
            run_queries(options, sessions, results)
            run_writes("create", sessions, results, choices)
        if options.suite != "baseline":
            run_writes("race", sessions, results, choices)
        results.data["completed"] = True
        results.data["passed"] = (all(m["errors"] == 0 for m in results.data["metrics"])
                                  and all(check["passed"] for check in results.checks))
        return 0 if results.data["passed"] else 1
    finally:
        results.raw.close()
        results.data["finished"] = now()
        results.flush()
        with ThreadPoolExecutor(max_workers=12) as pool:
            list(pool.map(Session.logout, sessions))


if __name__ == "__main__":
    sys.exit(main())
