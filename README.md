# NexusQueue

**Reliable Background Processing. Built for Scale.**

NexusQueue runs scheduled and asynchronous jobs outside the application that submits them. The developer console tracks task state, attempts, worker availability and failure recovery. PostgreSQL holds task state and results, Kafka delivers execution events, and Redis limits authentication requests.

## Console

The screenshots show real tasks executed in a local integration environment.

![Overview showing a completed task](docs/screenshots/overview.png)

[Sign-in screen](docs/screenshots/sign-in.png) · [Task details and attempt history](docs/screenshots/task-detail.png)

## Local setup

Use Docker Engine with Compose v2, or Docker Desktop with its WSL2 backend on Windows 11. Allocate at least 4 CPU cores and 8 GiB of memory for local builds and the running stack.

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/init-env.ps1
docker compose up --build -d
docker compose ps
```

Open the [console](http://localhost:8080) and register an account. For administrator access, set `NEXUS_ADMIN_EMAIL` and `NEXUS_ADMIN_PASSWORD` in `.env` before the first startup. A pre-existing account keeps its current role. To enable the controlled failure handler, set `NEXUS_DEMO_ENABLED=true` before starting the API and worker. Grafana is available at [localhost:3000](http://localhost:3000) with username `admin` and the generated `NEXUS_GRAFANA_PASSWORD`.

```powershell
docker compose logs -f api worker
docker compose up -d --scale worker=2
docker compose down
```

## Architecture

```mermaid
flowchart LR
    Console[React console] --> API[Spring Boot API]
    API --> Redis[(Redis rate limits)]
    API --> PG[(PostgreSQL)]
    PG --> Publisher[Transactional outbox publisher]
    Publisher --> Kafka[Kafka priority topics]
    Kafka --> Workers[Spring Boot workers]
    Workers --> PG
    Prometheus --> API
    Prometheus --> Workers
    Grafana --> Prometheus
```

The Maven reactor contains `nexusqueue-common` for migrations and task execution primitives, `nexusqueue-api` for HTTP and orchestration, `nexusqueue-worker` for Kafka consumption and execution, and a profile for full-stack integration tests. The React console uses Vite, TypeScript, TanStack Query and Recharts. See [architecture](docs/architecture.md) and [reliability](docs/reliability.md) for execution sequence and lifecycle.

## API example

Open [Swagger UI](http://localhost:8080/swagger-ui/index.html) or consult the [API reference](docs/api-reference.md). Export an access token obtained from registration or login as `NEXUS_TOKEN`.

```powershell
$Headers = @{ Authorization = "Bearer $env:NEXUS_TOKEN"; 'Idempotency-Key' = [guid]::NewGuid().ToString() }
$Body = @{ name = 'Checksum example'; type = 'CHECKSUM'; payload = @{ content = 'abc' }; priority = 'NORMAL'; maxAttempts = 3; timeoutSeconds = 30 } | ConvertTo-Json
$Task = Invoke-RestMethod -Method Post -Uri 'http://localhost:8080/api/v1/tasks' -Headers $Headers -ContentType 'application/json' -Body $Body
Invoke-RestMethod -Uri ('http://localhost:8080' + $Task.statusUrl) -Headers $Headers
```

## Verification commands

```powershell
mvn.cmd -f backend/pom.xml verify
npm.cmd --prefix frontend ci
npm.cmd --prefix frontend run lint
npm.cmd --prefix frontend test
npm.cmd --prefix frontend run build
mvn.cmd -f backend/pom.xml -Pintegration verify
```

The integration profile uses Testcontainers on Docker by default. PostgreSQL and Kafka can run natively with a temporary local Redis instance by setting `NEXUS_IT_REDIS_PORT`. Run browser tests with `npm.cmd --prefix frontend run test:e2e` against the Compose console with the development handler enabled. Install a Chromium browser with `npx playwright install chromium` from `frontend`, or set `NEXUS_BROWSER_CHANNEL` to an installed Chromium channel.

## Project documentation

- [Deployment](docs/deployment.md) and [troubleshooting](docs/troubleshooting.md)
- [Security design](docs/security.md) and [reporting](SECURITY.md)
- [Database design](docs/database-design.md), [system design](docs/system-design.md), and [architecture decisions](docs/adr/README.md)
- [Engineering report](docs/engineering-report.md)
- [Benchmark procedure and results](benchmarks/results/README.md)
- [Interview guide](docs/interview-guide.md) and [career profile](docs/career-profile.md)
- [Contributing](CONTRIBUTING.md), [changelog](CHANGELOG.md), and [license](LICENSE)

Future work includes recurring schedules, configurable retention, and additional authorized handlers.

Project owner and maintainer is **Kaushaindra Kumar**. [GitHub](https://github.com/kaushaindrakumar) · [LinkedIn](https://www.linkedin.com/in/kaushaindra-k-839601236)
