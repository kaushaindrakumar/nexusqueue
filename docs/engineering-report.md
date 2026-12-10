# NexusQueue release-readiness report

**Audit date** December 9, 2026

**Baseline** `6020b3c`

**Owner and maintainer** Kaushaindra Kumar

The existing implementation was reviewed and retained. Local verification supports a recruiter demo. Public release remains gated on Docker-backed verification, Spring remediation, and publishing approval.

## Verification

| Check | Result |
| --- | --- |
| Java compilation and packaging | Passed for API and worker. |
| Backend tests | 9 handler and database tests passed. |
| Native integration | 1 full-stack scenario passed using a real PostgreSQL server, Kafka KRaft broker, Redis instance and packaged worker. It covered Redis rate limiting, role checks, the correlation header on rejected requests, Kafka redelivery and recovery after a forced worker stop. |
| Frontend | TypeScript, ESLint and production build passed. All 5 Vitest tests passed. |
| Browser and responsiveness | All 4 Playwright scenarios passed in Microsoft Edge, including desktop at 1440 px and mobile at 400 px. See the coverage below. |
| Docker and WSL2 | The WSL command reported no installed distributions and Docker Engine/Desktop was unavailable. The checksum-verified standalone Compose CLI accepted all eight services. |
| Dependency and repository scan | npm audit found zero findings. Trivy reported zero secret findings and two Spring MVC dependency advisories. The baseline commit contains a non-noreply author address. The audit commit uses the confirmed GitHub no-reply address. No matching credential signatures or machine-specific home paths were found in the examined tracked files. |

## UI coverage and screenshots

Browser scenarios exercised registration, sign-in, task creation, scheduled cancellation, report download, result and attempt history, the dashboard time range, search, status, priority and handler filters, sorting, pagination disabled states, mobile navigation, theme settings, the dead-letter empty state, the monitoring view and Grafana link, maintainer links, logout, worker inventory, role changes and audit history. Retry, idempotency and dead-letter replay also passed through the HTTP API. External Grafana reachability and every edge case of every control remain outside this local run.

- [Desktop overview](screenshots/overview.png)
- [Mobile overview](screenshots/mobile-overview.png)
- [Sign-in](screenshots/sign-in.png)
- [Completed task and attempts](screenshots/task-detail.png)

The screenshots came from the running native test stack with synthetic test-account and task data. They were visually reviewed. At mobile width, the recent tasks table scrolls horizontally within its card.

## Findings and release gates

- Administrator changes now lock both account rows and recheck the actor inside the transaction. The integration suite checked role boundaries and the browser exercised an administrator role update. The two-administrator race was reviewed against the SQL locking sequence.
- The required Spring MVC features in the two advisories are absent from the application configuration. The scanner still reports both dependency findings. A same-line patched build requires enterprise access. A public Boot 4 migration requires its own full verification. [Source review and official advisories](release-audit.md)
- PostgreSQL, Kafka, Redis, API, worker and frontend passed natively. Their container startup and health checks, the Docker-backed Testcontainers path, Prometheus scraping, Grafana provisioning, and GitHub Actions execution remain pending.
- GitHub profile references were checked against the public maintainer profile. LinkedIn uses the supplied profile URL consistently. The profile could not be independently viewed during this audit. Review Git author metadata before public publication, with any history changes handled separately.

## Benchmark

See [measurements and workload boundaries](../benchmarks/results/README.md). The audit run completed 20 of 20 jobs with no failures and a submission p95 of 37.01 ms. The run measures a 20-job native local workload with two submitting clients, one worker, and completion observed by HTTP polling. It does not establish sustained capacity or production performance.

## Recommended publication order

1. On a Docker-capable runner, run the Compose and Testcontainers workflows and check all eight services, including the live Grafana dashboard.
2. Validate a supported Spring remediation and rerun the security gate.
3. Review author privacy and confirm the remote and public profile links. Obtain approval before any push or `v1.0.0` release.

Setup commands and portfolio material are in the [README](../README.md).
