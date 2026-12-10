# Benchmark results

A 20-task smoke benchmark on December 9, 2026 accepted and completed all 20 tasks without submission errors or terminal failures. The workload used checksum jobs spread across all three priorities, two concurrent clients, one worker, and three partitions per priority.

| Metric | Observed |
| --- | ---: |
| Submission rate | 90.51 requests/s |
| Observed completion rate | 15.95 tasks/s |
| Submission latency, p50 / p95 / p99 | 22.42 / 30.77 / 35.07 ms |
| Observed completion latency, p50 / p95 / p99 | 757.63 / 1,129.25 / 1,168.06 ms |

Environment was Windows 11 build 26200, Intel Core i7-13650HX with 20 logical processors and 15.7 GiB of RAM, Java 21, native PostgreSQL 14.25, Kafka KRaft 3.9.2, and temporary Redis 8.12.2. The worker used two high-priority listeners and one listener each for normal and low priorities. The client polled status over HTTP, so completion measures include polling delay. See the [raw results](native-smoke-2026-12-09.json).

Run the equivalent load script with Python 3 and either a `NEXUS_TOKEN` or a test user's `NEXUS_EMAIL` and `NEXUS_PASSWORD` in the environment.

```powershell
python benchmarks/scripts/measure.py --url http://localhost:8080 --count 20 --concurrency 2
```

Use `--concurrency 1` for sequential submission and `--retries 1` against a development stack for a controlled retry workload. The optional [k6 script](../scripts/submit.js) tags submission and inspection requests separately. For larger runs, record infrastructure versions, replicas, partitions, CPU and memory with the output. Resource utilization, scaled replicas, and recovery time under load remain unmeasured. The integration suite separately verified recovery after a forced worker stop.
