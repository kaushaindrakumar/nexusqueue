# Benchmark results

The baseline 20-task smoke benchmark on December 9, 2026 accepted and completed all 20 tasks without submission errors or terminal failures. The workload used checksum jobs spread across all three priorities, two concurrent clients, one worker, and three partitions per priority.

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

Use `--concurrency 1` for sequential submission and `--retries 1` against a development stack for a controlled retry workload. For larger runs, record infrastructure versions, replicas, partitions, CPU and memory with the output. Resource utilization, scaled replicas, and recovery time under load remain unmeasured. The integration suite separately verified recovery after a forced worker stop.

## Audit rerun

The final audit reran the same 20-job mixed-priority workload. It accepted and completed all 20 jobs with zero submission or terminal errors. The client observed 140.14 submissions/s and 16.88 completions/s in this short run. Submission latency was 7.41 / 37.01 / 37.24 ms at p50 / p95 / p99. Observed completion latency was 691.66 / 1,048.65 / 1,050.83 ms. [Raw audit run](native-audit-2026-12-09.json)

These measurements are single-host smoke samples. At 20 observations p95 and p99 describe a few individual jobs. The completion stopwatch includes post-submission polling. Submission rate measures the short request burst, while completion rate includes scheduling and observation time. Differences between runs do not establish a performance improvement.

## Docker release validation

On December 10, 2026, Docker Engine 29.10.1 and Compose 5.8.1 ran the eight-service stack on a Windows 11 WSL2 host with 20 logical CPUs and 7.611 GiB available to Docker. Four clients submitted 100 checksum jobs across the three priorities to one worker deployment. All 100 were accepted and completed. The run returned zero submission errors, failed tasks, or pending tasks.

| Measurement | Observed |
| --- | ---: |
| Submission burst | 213.86 requests/s |
| Observed completion | 34.00 tasks/s |
| Submission latency p50 / p95 / p99 | 12.17 / 36.46 / 78.50 ms |
| Observed completion latency p50 / p95 / p99 | 2,220.59 / 2,456.24 / 2,482.39 ms |

The timing includes status polling and reflects a short local burst on one worker. It does not establish production capacity or sustained throughput. [Raw Docker run](docker-release-2026-12-10.json)
