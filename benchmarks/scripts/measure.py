"""Measure API submission and observed completion over real HTTP."""
import argparse
import concurrent.futures
import json
import math
import os
import platform
import time
import urllib.request
import uuid


def request(root, path, payload=None, token=None):
    data = json.dumps(payload).encode() if payload is not None else None
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    if data is not None and path == "/tasks":
        headers["Idempotency-Key"] = str(uuid.uuid4())
    req = urllib.request.Request(root + "/api/v1" + path, data=data, headers=headers)
    with urllib.request.urlopen(req, timeout=10) as response:
        return json.load(response)


def percentiles(values):
    ordered = sorted(values)
    if not ordered:
        return {}
    return {
        f"p{percent}": round(ordered[math.ceil(percent * len(ordered) / 100) - 1], 2)
        for percent in (50, 95, 99)
    }


def measure(root, token, count, concurrency, retries):
    priorities = ("HIGH", "NORMAL", "LOW")

    def submit(index):
        start = time.perf_counter()
        job = {
            "name": f"Benchmark job {index}",
            "type": "DEMO_FAILURE" if retries else "CHECKSUM",
            "payload": {"failures": retries} if retries else {"content": "nexusqueue"},
            "priority": priorities[index % len(priorities)],
            "maxAttempts": retries + 1,
            "timeoutSeconds": 15,
        }
        try:
            response = request(root, "/tasks", job, token)
            return response["id"], start, (time.perf_counter() - start) * 1000
        except (OSError, ValueError) as error:
            return error

    start = time.perf_counter()
    with concurrent.futures.ThreadPoolExecutor(max_workers=concurrency) as pool:
        submissions = list(pool.map(submit, range(count)))
    submitted_in = time.perf_counter() - start
    accepted = [row for row in submissions if isinstance(row, tuple)]
    pending = {task: submitted_at for task, submitted_at, _ in accepted}
    completion = []
    failed = 0
    deadline = time.perf_counter() + 60
    while pending and time.perf_counter() < deadline:
        for task, submitted_at in list(pending.items()):
            outcome = request(root, "/tasks/" + task, token=token)["status"]
            if outcome == "COMPLETED":
                completion.append((time.perf_counter() - submitted_at) * 1000)
                del pending[task]
            elif outcome in {"FAILED", "DEAD_LETTERED", "CANCELLED"}:
                failed += 1
                del pending[task]
        if pending:
            time.sleep(0.2)
    measured_in = time.perf_counter() - start
    return {
        "workload": {"count": count, "client_concurrency": concurrency, "failures_per_task": retries},
        "host": {"platform": platform.platform(), "logical_cpus": os.cpu_count()},
        "accepted": len(accepted),
        "completed": len(completion),
        "submission_errors": count - len(accepted),
        "failed": failed,
        "still_pending": len(pending),
        "submission_requests_per_second": round(count / submitted_in, 2),
        "observed_completion_per_second": round(len(completion) / measured_in, 2),
        "submission_latency_ms": percentiles([latency for _, _, latency in accepted]),
        "observed_completion_latency_ms": percentiles(completion),
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--url", default=os.environ.get("NEXUS_URL", "http://localhost:8080"))
    parser.add_argument("--count", type=int, default=20)
    parser.add_argument("--concurrency", type=int, default=2)
    parser.add_argument("--retries", type=int, choices=(0, 1, 2), default=0)
    args = parser.parse_args()
    if args.count < 1 or args.concurrency < 1:
        parser.error("count and concurrency must be positive")
    root = args.url.rstrip("/")
    token = os.environ.get("NEXUS_TOKEN")
    if not token:
        token = request(root, "/auth/login", {
            "email": os.environ["NEXUS_EMAIL"], "password": os.environ["NEXUS_PASSWORD"],
        })["accessToken"]
    result = measure(root, token, args.count, args.concurrency, args.retries)
    print(json.dumps(result, indent=2))
    return int(any(result[field] for field in ("submission_errors", "failed", "still_pending")))


if __name__ == "__main__":
    raise SystemExit(main())
