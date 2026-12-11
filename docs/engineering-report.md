# NexusQueue release-readiness report

**Audit dates** December 9–10, 2026

**Baseline** `6020b3c`

**Owner and maintainer** Kaushaindra Kumar

The existing implementation was reviewed and retained. Local verification supports a recruiter demo. The local Boot 4 candidate passed native regression. Docker-backed verification passed. Publication remains gated by runtime image findings, Git author privacy review, and publishing approval.

## Spring Boot 4 candidate

On December 10 the separate branch evaluated Spring Boot 4.1.3, Spring Framework 7.0.11, and springdoc 3.1.1. The code retains the existing APIs, task model, and database migration. The native suite verified the existing request fingerprint, generated OpenAPI documentation, Swagger UI, and both Actuator health and Prometheus endpoints.

| Check | Candidate result |
| --- | --- |
| Backend build and tests | Maven verify passed with 9 handler and persistence tests and 1 native full-stack scenario. |
| Frontend and browser | TypeScript, ESLint, build, 5 Vitest tests, and 4 Playwright scenarios passed. npm audit reported zero findings. |
| Spring advisories and secrets | An all-severity Trivy workspace scan resolved spring-webmvc 7.0.11 and reported zero vulnerability or secret findings. Both named CVEs are covered by this Framework version. |
| Native monitoring | Prometheus 3.5.1 scraped both management endpoints. Grafana 12.3.8 returned both targets as up through the provisioned Prometheus data source and loaded the provisioned NexusQueue dashboard. The smoke test used temporary loopback targets and local provisioning paths. |
| Compose and CI | The standalone CLI validated all eight service definitions. actionlint passed. Container startup and the Docker-backed GitHub Actions run remain unverified. |
| Git author metadata | The initial commit retains a non-no-reply address. The prior audit commit and the candidate use the maintainer's GitHub no-reply identity. |

## Docker release validation

Docker Engine 29.10.1, Compose 5.8.1, and the desktop-linux context ran the isolated stack on WSL2 with 20 logical CPUs and 7.611 GiB of Docker memory.

| Check | Observed result |
| --- | --- |
| Compose | All eight services built or pulled and reported healthy. PostgreSQL and Redis probes passed, and Kafka listed the four application task topics. Swagger was available through nginx. |
| Regression | Maven passed 9 tests and 1 Docker-backed integration scenario. Clean npm install, type checking, ESLint, production build, 5 Vitest tests, and 4 Playwright scenarios against nginx passed. |
| Networking and monitoring | Grafana queried both API and worker scrape targets through its provisioned Prometheus data source. The provisioned dashboard loaded before and after restart. |
| Persistence and recovery | PostgreSQL retained a completed task, Kafka retained partition offsets, and Prometheus retained both pre-restart scrape series. A fresh post-restart task completed with the expected SHA-256 result. |
| Workload | 100 of 100 checksums completed with four clients and one worker deployment. Submission p95 was 36.46 ms and observed completion p95 was 2,456.24 ms. See [benchmark evidence](../benchmarks/results/README.md). |
| Repository and CI | The source and dependency scan reported zero findings, npm audit reported zero, and actionlint passed. Local execution covered the workflow commands. Hosted GitHub Actions execution remains pending. |

### Runtime image security

Trivy 0.69.3 scanned the eight deployed image filesystems at all severities. The repository scan was clean, while the images reported 24 critical and 414 high findings when counted per image. The same advisory can occur in several images or packages. The scanner count does not establish exploitability in the running service. No image secret findings were reported. [Scan summary and high/critical details](docker-image-scan-2026-12-10.json)

| Service | Critical | High | Medium | Low | Other | Secrets |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| postgres | 1 | 58 | 52 | 16 | 6 | 0 |
| kafka | 6 | 71 | 103 | 68 | 0 | 0 |
| redis | 4 | 66 | 88 | 21 | 6 | 0 |
| api | 0 | 3 | 89 | 15 | 0 | 0 |
| worker | 0 | 3 | 89 | 15 | 0 | 0 |
| frontend | 9 | 95 | 129 | 110 | 2 | 0 |
| prometheus | 2 | 51 | 49 | 6 | 9 | 0 |
| grafana | 2 | 67 | 84 | 86 | 11 | 0 |

Docker stats sampled the release containers approximately every five seconds across startup, browser tests, the workload, restart, and security scanning. The highest sampled per-container CPU was 216.19% (api), where 100% represents one logical CPU. The highest sampled per-container memory was 521 MiB (api). These are observed peaks across the validation window. The brief benchmark is shorter than a full sampling interval. [Per-service observations](../benchmarks/results/docker-resources-2026-12-10.json)

## December 9 baseline verification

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

The screenshots came from the running Docker Compose stack with synthetic test-account and task data. They were visually reviewed. At mobile width, the recent tasks table scrolls horizontally within its card.

## Findings and release gates

- Administrator changes now lock both account rows and recheck the actor inside the transaction. The integration suite checked role boundaries and the browser exercised an administrator role update. The two-administrator race was reviewed against the SQL locking sequence.
- The Boot 3 baseline remains affected by the two Spring MVC dependency findings. The verified Boot 4 candidate uses the public patched Framework train. [Source review and official advisories](release-audit.md)
- PostgreSQL, Kafka, Redis, API, worker and frontend passed natively. Both the native and Docker-backed checks passed, including Compose health, monitoring, and the Testcontainers integration. Hosted GitHub Actions execution remains pending.
- GitHub profile references were checked against the public maintainer profile. LinkedIn uses the supplied profile URL consistently. The profile could not be independently viewed during this audit. Review Git author metadata before public publication, with any history changes handled separately.

## Benchmark

See [measurements and workload boundaries](../benchmarks/results/README.md). The audit run completed 20 of 20 jobs with no failures and a submission p95 of 37.01 ms. The run measures a 20-job native local workload with two submitting clients, one worker, and completion observed by HTTP polling. It does not establish sustained capacity or production performance.

## Recommended publication order

1. The seven-image default release gate passed. Grafana is optional and loopback-only, with three open high findings. Reassess the optional profile when a supported Grafana image incorporates the fixes. See the [runtime image remediation report](runtime-image-remediation.md).
2. Confirm the hosted CI result at the approved destination before accepting the release.
3. Review author privacy and confirm the remote and public profile links. Obtain approval before any push or `v1.0.0` release.

Setup commands and portfolio material are in the [README](../README.md).
