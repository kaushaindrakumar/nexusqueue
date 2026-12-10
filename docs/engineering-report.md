# NexusQueue release-readiness report

**Audit dates** December 9–10, 2026

**Baseline** `6020b3c`

**Owner and maintainer** Kaushaindra Kumar

The existing implementation was reviewed and retained. Local verification supports a recruiter demo. The local Boot 4 candidate passed native regression. Public release still requires Docker-backed verification, Git author privacy review, and publishing approval.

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

The screenshots came from the running native test stack with synthetic test-account and task data. They were visually reviewed. At mobile width, the recent tasks table scrolls horizontally within its card.

## Findings and release gates

- Administrator changes now lock both account rows and recheck the actor inside the transaction. The integration suite checked role boundaries and the browser exercised an administrator role update. The two-administrator race was reviewed against the SQL locking sequence.
- The Boot 3 baseline remains affected by the two Spring MVC dependency findings. The verified Boot 4 candidate uses the public patched Framework train. [Source review and official advisories](release-audit.md)
- PostgreSQL, Kafka, Redis, API, worker and frontend passed natively. The native Prometheus and Grafana smoke passed. Compose container startup, health checks, DNS discovery and provisioning mounts, Docker-backed Testcontainers, and GitHub Actions execution remain pending.
- GitHub profile references were checked against the public maintainer profile. LinkedIn uses the supplied profile URL consistently. The profile could not be independently viewed during this audit. Review Git author metadata before public publication, with any history changes handled separately.

## Benchmark

See [measurements and workload boundaries](../benchmarks/results/README.md). The audit run completed 20 of 20 jobs with no failures and a submission p95 of 37.01 ms. The run measures a 20-job native local workload with two submitting clients, one worker, and completion observed by HTTP polling. It does not establish sustained capacity or production performance.

## Recommended publication order

1. On a Docker-capable runner, run the Compose and Testcontainers workflows and check all eight services, including the live Grafana dashboard.
2. Run the unchanged security gate on the Docker-backed CI runner before accepting the Boot 4 candidate.
3. Review author privacy and confirm the remote and public profile links. Obtain approval before any push or `v1.0.0` release.

Setup commands and portfolio material are in the [README](../README.md).
