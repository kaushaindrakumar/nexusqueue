# Deployment

Follow the [README](../README.md) to generate local passwords and start the stack. Compose reads `.env` from the project root. Set `NEXUS_WORKER_REPLICAS`, `NEXUS_PARTITIONS`, and per-priority concurrency with `NEXUS_WORKER_HIGH`, `NEXUS_WORKER_NORMAL`, and `NEXUS_WORKER_LOW`. Set `NEXUS_WORKER_STALE_SECONDS` to change the offline threshold (20 seconds by default). Changes to partition counts can change key placement. Set them before loading data whenever possible.

Flyway runs automatically on startup. Inspect `docker compose logs api worker` and `docker compose ps` before submitting jobs. `docker compose down` stops services and preserves volumes. Back up PostgreSQL and Kafka data before upgrades. Use a non-production environment to test recovery procedures.

On Windows 11, confirm the WSL2 engine can run Linux containers by inspecting `docker info`. The Maven wrapper supports Java 21 on Linux and Windows. Run `backend/mvnw.cmd -f backend/pom.xml verify` or run the shell wrapper from the backend directory.
