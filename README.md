# NexusQueue

NexusQueue schedules background jobs and tracks each execution attempt. The API and worker use Java 21 and Spring Boot 4.1.3. Submit a checksum, CSV analysis, or report through the console or REST API, then follow it through the queue to its result.

**Owner and maintainer**

Kaushaindra Kumar · [GitHub](https://github.com/kaushaindrakumar) · [LinkedIn](https://www.linkedin.com/in/kaushaindra-k-839601236)

![NexusQueue dashboard showing a completed checksum job](docs/screenshots/overview.png)

[Mobile overview](docs/screenshots/mobile-overview.png) · [Sign-in](docs/screenshots/sign-in.png) · [Task details and attempt history](docs/screenshots/task-detail.png) · [Five-minute demo](docs/interview-guide.md#five-minute-demonstration)

## How a job runs

```mermaid
flowchart LR
    Console[React console] -->|REST and JWT| API[Spring Boot API]
    API -->|Authentication throttling| Redis[(Redis)]
    API -->|Jobs, leases, attempts, outbox| DB[(PostgreSQL)]
    DB -->|Due outbox entries| API
    API -->|Publish execution event| Kafka[Kafka priority topics]
    Kafka -->|Deliver event| W[Spring Boot worker]
    W -->|Claim and persist result| DB
    Prom[Prometheus] -->|Scrape| API
    Prom -->|Scrape| W
    Grafana[Optional Grafana] -.->|Query| Prom
```

PostgreSQL owns task state. The scheduler updates due jobs and inserts outbox events in one transaction. A worker claims the expected attempt in PostgreSQL before running a handler. An expired lease can trigger a retry, and a stale attempt cannot overwrite the result of a later attempt. Delivery is at least once. External side effects would require their own idempotency strategy. [Architecture](docs/architecture.md) · [Reliability](docs/reliability.md)

## Run locally

Use Docker Engine with Compose, or Docker Desktop with the WSL2 backend on Windows 11. Confirm the engine is running with `docker info`.

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/init-env.ps1
docker compose up --build -d --wait
docker compose ps
```

1. Open the [console](http://localhost:8080) and create a developer account.
2. Submit a **Checksum** task with payload `{"content":"abc"}`. Open its details to inspect the persisted SHA-256 result and attempt history.
3. Open [Swagger UI](http://localhost:8080/swagger-ui/index.html) for the HTTP contract. See the [API reference](docs/api-reference.md) for headers and examples.

For administrative views, set `NEXUS_ADMIN_EMAIL` and `NEXUS_ADMIN_PASSWORD` in the generated `.env` before startup. Set `NEXUS_DEMO_ENABLED=true` to enable the development-only failure simulation.

```powershell
docker compose logs -f api worker
docker compose down
```

## Optional Grafana dashboard

Prometheus runs and scrapes the API and worker in the default stack. To open the provisioned Grafana dashboard on a trusted development machine, keep a unique `NEXUS_GRAFANA_PASSWORD` in `.env` and run:

```powershell
docker compose --profile monitoring up --build -d --wait grafana
```

Sign in at [localhost:3000](http://localhost:3000) as `admin` with the generated password. For an existing volume, use its configured administrator password. Grafana listens on host loopback. Keep it off public interfaces and reverse proxies while the three bundled high-severity findings remain open. See the [security policy](SECURITY.md#runtime-images-and-optional-grafana).

To return to the default stack, including after upgrading from a version that started Grafana automatically, run `docker compose --profile monitoring stop grafana`. The dashboard provisioning and named volume are preserved. Use `docker compose --profile monitoring down` to stop the entire project when the profile is active.

## Verify the project

```powershell
mvn.cmd -B -f backend/pom.xml -Pintegration verify
npm.cmd --prefix frontend ci
npm.cmd --prefix frontend run typecheck
npm.cmd --prefix frontend run lint
npm.cmd --prefix frontend test
npm.cmd --prefix frontend run build
npm.cmd --prefix frontend audit
```

The Maven integration profile uses Testcontainers by default. It also supports a real native Kafka broker, PostgreSQL, and a local Redis runtime for development verification without Docker. For Playwright against Compose, enable the failure simulation, install Chromium from `frontend` with `npx playwright install chromium`, then run `npm.cmd --prefix frontend run test:e2e`. With an existing Microsoft Edge installation, set `NEXUS_BROWSER_CHANNEL=msedge`. Supply the bootstrap administrator credentials through `NEXUS_E2E_ADMIN_EMAIL` and `NEXUS_E2E_ADMIN_PASSWORD` to include the administrator browser scenario.

## Evidence and release status

- [Engineering audit](docs/engineering-report.md) and [progress](PROGRESS.md)
- [Benchmark measurements and limitations](benchmarks/results/README.md)
- [Source audit and Spring advisory analysis](docs/release-audit.md)
- [Interview guide](docs/interview-guide.md) and [career profile](docs/career-profile.md)
- [Deployment](docs/deployment.md), [troubleshooting](docs/troubleshooting.md), [security](docs/security.md), [architecture decisions](docs/adr/README.md), [changelog](CHANGELOG.md), and [license](LICENSE)

The portfolio demonstrates the native local workflow. The Boot 4 candidate passed both native and Docker-backed regression. The screenshots above were captured through the Compose frontend. Public release remains gated on runtime image findings, the historical Git author address review, and publishing approval.
