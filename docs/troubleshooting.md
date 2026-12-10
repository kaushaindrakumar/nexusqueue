# Troubleshooting

| Symptom | Check |
| --- | --- |
| Docker client unavailable | Confirm Docker Desktop and WSL2 are installed and the Linux engine is running. |
| API fails on startup | Inspect `docker compose logs api` for a missing secret, PostgreSQL credentials, or a migration failure. |
| Authentication returns 503 | Check the Redis container and API Redis hostname. |
| Tasks stay queued | Check Kafka health, outbox publication warnings, consumer group assignments, and worker heartbeats. |
| Tasks remain running after a crash | Recovery waits for the executed task's timeout plus the lease grace period. Inspect attempt history afterward. |
| Demo submission returns 400 | Set `NEXUS_DEMO_ENABLED=true` for both API and worker and recreate those containers. |
| Browser suite cannot start Chromium | Install Playwright Chromium or select an installed Chromium channel using `NEXUS_BROWSER_CHANNEL`. |
| Account registration works but worker inventory is unavailable | Set administrator bootstrap credentials before creating that account and sign in as the administrator. |
