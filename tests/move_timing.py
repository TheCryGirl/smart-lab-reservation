"""P02 add-on. Run last, on a dedicated 18086 teaching fixture only.

Fifty new demo bookings, one synchronized move each, then ordinary cancellation.
Leaves cancelled orders, events and messages for inspection. No DELETE or UPDATE SQL.
"""
import argparse
from concurrent.futures import ThreadPoolExecutor
import json
from pathlib import Path
from threading import Barrier
from time import perf_counter
import load as lab

N = 50


def pair_slots():
    # Two spare slots suffice for three rooms even if two room counts are odd.
    slots = lab.choose_slots(2*N+2)
    before, after = [], []
    for room in (1, 2, 3):
        rows = [s for s in slots if s["lab_id"] == room]
        split = len(rows)//2
        for old, new in zip(rows[:split], rows[split:]):
            before.append(old)
            after.append(dict(new, device_id=old["device_id"]))
    lab.require(len(before) >= N, "Use a clean demo copy with 50 disjoint move pairs")
    return before[:N], after[:N]


def inspect(ids, expected, version):
    joined = ",".join(map(str, ids))
    rows = lab.sql(f"""
        SELECT b.id,b.user_id,b.lab_id,b.device_id,b.day,b.start_slot,b.end_slot,b.version,b.status,
          (SELECT COUNT(*) FROM booking_event e WHERE e.booking_id=b.id),
          (SELECT COUNT(*) FROM inbox i JOIN booking_event ev ON ev.id=i.event_id
           WHERE ev.booking_id=b.id AND i.user_id=b.user_id),
          (SELECT COUNT(*) FROM booking_event e WHERE e.booking_id=b.id AND e.version=b.version
           AND e.kind=CASE b.version WHEN 1 THEN 'CREATED' WHEN 2 THEN 'MOVED' ELSE 'CANCELLED' END)
        FROM booking b WHERE b.id IN ({joined}) ORDER BY b.user_id
    """)
    status = "CANCELLED" if version == 3 else "ACTIVE"
    wanted = []
    for uid, (bid, slot) in enumerate(zip(ids, expected), 1):
        wanted.append(list(map(str, [bid, uid, slot["lab_id"], slot["device_id"], slot["day"],
                                     slot["start_slot"], slot["end_slot"], version, status, version, version, 1])))
    return {"version": version, "state": status, "rows": rows, "matches": rows == wanted}


def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("--confirm-local-labdb", action="store_true")
    cli.add_argument("--out", type=Path, required=True)
    args = cli.parse_args()
    if not args.confirm_local_labdb:
        cli.error("This add-on retains demo history. Confirm the unused local fixture explicitly.")
    version = lab.check_demo()
    before, after = pair_slots()
    out = args.out
    out.mkdir(exist_ok=False, parents=True)
    watermark = int(lab.sql("SELECT COALESCE(MAX(id),0) FROM booking")[0][0])
    report = dict(mysql=version, started=lab.now(), completed=False, checks=[], source=before, target=after,
                  note="Untimed setup and cancellation. Cancelled rows and all events are retained.")
    sessions = [lab.Session(i+1) for i in range(N)]
    def save():
        lab.save_json(out / "move.json", report)
    def check(ids, planned, step):
        state = inspect(ids, planned, step)
        report["checks"].append(state)
        save()
        lab.require(state["matches"], "Order, event or message mismatch. Stop and inspect move.json")
    try:
        save()
        with ThreadPoolExecutor(max_workers=8) as pool:
            list(pool.map(lab.Session.login, sessions))
        created, _ = lab.run_group(sessions, "create", slots=before)
        report["setup"] = created
        save()
        ids = [row[4] for row in created]
        lab.require(len(set(ids)) == N and min(ids) > watermark and
                    all(r[3] == "ok" and r[0] == i for i, r in enumerate(created, 1)),
                    "Unexpected setup result. Inspect move.json before further changes.")
        check(ids, before, 1)
        start = []
        gate = Barrier(N, action=lambda: start.append(perf_counter()), timeout=45)
        def change(session, cancel=False):
            i = session.uid - 1
            bid = ids[i]
            payload = {"version": 2} if cancel else {
                key: after[i][key] for key in ("day", "start_slot", "end_slot")}
            if not cancel:
                payload["version"] = 1
            route = "/bookings/%d/%s" % (bid, "cancel" if cancel else "move")
            body = json.dumps(payload).encode()
            session.http.close()
            if not cancel:
                gate.wait()
            ms, http, data = session.request(route, body)
            valid = http == 200 and isinstance(data, dict) and data.get("id") == bid
            return (session.uid, round(ms, 5), http, "ok" if valid else "error", bid), perf_counter()
        with ThreadPoolExecutor(max_workers=N) as pool:
            run = list(pool.map(change, sessions))
        rows = [item[0] for item in run]
        elapsed = max(t for _, t in run) - start[0]
        report["raw"] = rows
        report["metric"] = lab.summarize("after", "move", N, rows, elapsed)
        save()
        check(ids, after, 2)
        # Only verified, newly issued ids at version 2 are passed to the normal application endpoint.
        with ThreadPoolExecutor(max_workers=8) as pool:
            report["cancellations"] = [x[0] for x in pool.map(lambda s: change(s, True), sessions)]
        save()
        check(ids, after, 3)
        report["completed"] = True
        print(json.dumps(report["metric"]))
    finally:
        report["finished"] = lab.now()
        save()
        with ThreadPoolExecutor(max_workers=8) as pool:
            list(pool.map(lab.Session.logout, sessions))


if __name__ == "__main__":
    main()
