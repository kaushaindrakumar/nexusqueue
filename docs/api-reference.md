# API reference

Base path is `/api/v1`. Use `Authorization: Bearer <accessToken>` for protected endpoints. Responses include `X-Correlation-ID`. A valid UUID supplied as that header flows through tasks and Kafka events. Validation, authorization and state errors return Problem Details.

| Method and path | Use |
| --- | --- |
| POST `/auth/register` | Create an account from name, email and password. Returns a bearer token and profile. |
| POST `/auth/login` | Exchange email and password for a one-hour token. |
| GET `/auth/me` | Read the authorized user's profile. |
| POST `/tasks` | Submit immediate or delayed work. Returns 202 with ID, status, status URL and Location. |
| GET `/tasks` | List tasks using status, priority, type, search, ascending, page and size. |
| GET `/tasks/{id}` | Read task metadata, payload and result. |
| GET `/tasks/{id}/attempts` | Read numbered attempts, worker IDs, durations and sanitized errors. |
| POST `/tasks/{id}/cancel` | Cancel eligible tasks before execution. |
| POST `/tasks/{id}/retry` | Retry a permanently failed task within the replay budget. |
| GET `/tasks/{id}/artifacts` | List available artifacts. |
| GET `/tasks/{id}/artifacts/{artifactId}` | Download one authorized artifact. |
| GET `/workers` and `/workers/{id}` | Read administrator-only worker health. |
| GET `/dead-letter` | Read paged dead-lettered tasks. |
| POST `/dead-letter/{id}/replay` | Replay a dead-lettered task. |
| GET `/dashboard/{summary,throughput,failures}` | Read dashboard data. Pass hours from 1 to 168. |
| GET `/admin/users` and `/admin/audit-logs` | Read paged administrator inventory and audit data. |
| PATCH `/admin/users/{id}/role` | Assign ADMIN, DEVELOPER or VIEWER. |

Example payloads:

```json
{"name":"Checksum","type":"CHECKSUM","payload":{"content":"abc"},"priority":"NORMAL","maxAttempts":3,"timeoutSeconds":30}
```

```json
{"id":"00000000-0000-4000-8000-000000000001","status":"PENDING","statusUrl":"/api/v1/tasks/00000000-0000-4000-8000-000000000001"}
```

For delayed work, add an ISO-8601 UTC `scheduledAt` string. An optional `Idempotency-Key` header can be reused for the original submission. A conflicting submission returns HTTP 409. See the [README](../README.md) for a PowerShell example and Swagger UI link.
