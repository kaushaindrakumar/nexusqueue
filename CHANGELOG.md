# Changelog

## Unreleased · v1.0.0

- Keep Prometheus in the seven-service default stack and make Grafana an opt-in, loopback-only monitoring profile with the existing provisioned dashboard.
- Verify zero critical, high and secret findings across the seven default runtime images. Track three unresolved highs separately in the optional Grafana image.

- Record the Docker-backed release regression, restart and monitoring checks, controlled benchmark, and runtime image findings.
- Refresh the dashboard, mobile, sign-in, and task-detail screenshots from the live Compose stack.

- Update the release candidate to Spring Boot 4.1.3 and Spring Framework 7.0.11 for CVE-2026-47884 and CVE-2026-47890.
- Preserve request fingerprints from the previous release baseline and verify Swagger, application health, and metrics endpoints.
- Add a CI check for both Prometheus scrape jobs and the provisioned Grafana dashboard.

- Recheck administrator authorization under row locks during concurrent role changes.
- Apply request correlation IDs before authentication so rejected requests stay traceable.
- Expand native and browser verification, refresh application screenshots, and document release and benchmark limitations.

- Authenticated job submission, scheduling, status tracking and PostgreSQL persistence.
- Kafka priority queues, transactional outbox, bounded worker execution, retries and replay.
- Checksum, CSV, JSON reports and opt-in failure simulation.
- React console, Compose topology, operational monitoring and verification tooling.
