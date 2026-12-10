# NexusQueue engineering report

## Delivered

The repository contains independently executable Java 21 API and worker applications, versioned PostgreSQL migrations, a React and TypeScript console, and local deployment and monitoring configuration. The project owner and maintainer is Kaushaindra Kumar. The repository defaults to the MIT license.

The scheduler commits due-task transitions and Kafka outbox entries together. Workers claim numbered attempts atomically, execute bounded handlers, and persist results and artifacts. Retry, replay, and lease recovery keep an attempt ledger. Redis enforces throttling on registration and login. The dashboard and browser screenshots use the real application and persisted data.

## Verification environment

The Windows host provides Java, Maven and Node. Docker Engine and WSL2 were unavailable. A standalone, checksum-verified Compose CLI validated the eight-service configuration without starting containers. Java and browser verification used native PostgreSQL and a real KRaft Kafka broker in the test harness, a temporary loopback Redis runtime and a packaged worker process. This environment exercises the API contracts and worker behavior, while the Compose image builds, startup, Prometheus scrapes and Grafana provisioning still require a Docker-capable host.

## Verification results

| Check | Result |
| --- | --- |
| Maven compilation and packaging | Passed for API and worker |
| Java handler and PostgreSQL tests | 9 passed |
| Java full-stack profile | 1 scenario passed with real HTTP, Redis, Kafka, PostgreSQL and a packaged worker |
| Frontend checks | TypeScript, production build and ESLint passed. All 5 Vitest tests passed. |
| Browser end-to-end | 2 Playwright workflows passed in Microsoft Edge. The run exercised sign-in, task submission, persisted results, controlled retries, dead-letter replay, light theme and mobile navigation. |
| Reliability | Verified concurrent claims, Kafka redelivery, duplicate submissions, atomic outbox rollback, and recovery from a forced worker stop. |
| Compose configuration | The standalone Compose CLI accepted the file and resolved all eight services. |
| Dependency and secret checks | npm audit reported zero findings. The Trivy high/critical scan reported zero possible secrets and two Spring MVC dependency advisories after version updates. |
| Smoke benchmark | 20 of 20 mixed-priority jobs completed. Observed p95 submission latency was 30.77 ms. See [results](../benchmarks/results/README.md). |

## Remaining release work

- Run GitHub Actions and the Compose image build and smoke tests on a Docker-capable runner.
- Resolve or formally evaluate the Spring MVC findings on the public Spring Boot 3.5 line. The project uses JSON REST and polling. The advisories describe configurations involving XSLT-based view rendering and server-sent view fragments, which the application does not configure. A patched 6.2 release requires enterprise access, while a supported open-source upgrade changes the requested Boot major version. [Spring advisory CVE-2026-47884](https://spring.io/security/cve-2026-47884/) · [Spring advisory CVE-2026-47890](https://spring.io/security/cve-2026-47890/)
- Run sustained traffic and multiple worker replicas on the Compose topology. Measure CPU, memory, and recovery durations under load.
- The deployment topology uses one broker and one database. External effects need independent deduplication, running jobs use timeout and lease recovery, and the initial implementation retains artifacts and history in PostgreSQL. Recurring cron schedules and optional orchestration features are deferred.

## Local setup

Follow the [README](../README.md) to generate environment secrets and start the stack. See the [deployment guide](deployment.md) for worker scaling, service health and migration guidance.
