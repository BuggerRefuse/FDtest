# FDtest API Contract (v1)

Base prefix: `/api`
Auth header: `Authorization: Bearer <jwt>`
Unified response: `{ "code": 0, "message": "ok", "data": ... }`
Error codes: 400 validation, 401 unauthenticated, 403 forbidden, 404 not found, 409 conflict, 500 internal error.

## Implemented - Platform module

| Method | Path | Auth | Description |
| --- | --- | --- | --- |
| POST | `/api/auth/register` | public | Register a normal user |
| POST | `/api/auth/login` | public | Login, returns JWT and user view |
| GET | `/api/auth/me` | user | Current user profile |
| POST | `/api/auth/password` | user | Change own password |
| GET | `/api/platform/status` | public | Backend version, database/redis health, counts |
| GET | `/api/audit/logs?page=&size=&keyword=` | admin | Paged audit log query |
| GET | `/api/users?page=&size=` | admin | Paged user list |

## Implemented - Challenge platform module

| Method | Path | Auth | Description |
| --- | --- | --- | --- |
| GET | `/api/scenarios` | user | List scenarios discovered from `challenges/*/meta.json` with solved state |
| GET | `/api/scenarios/{sceneId}` | user | Scenario detail |
| POST | `/api/scenarios/{sceneId}/launch` | user | Launch a dedicated instance through scheduler |
| GET | `/api/instances` | user | List current user's instances |
| GET | `/api/instances/{instanceId}` | user | Query owned instance status |
| DELETE | `/api/instances/{instanceId}` | user | Release owned instance |
| POST | `/api/instances/{instanceId}/access` | user | Set short-lived instance session cookie and return access URL |
| POST | `/api/scenarios/{sceneId}/submit` | user | Submit flag, call `/verify`, record progress |
| GET | `/api/progress` | user | Current user's progress summary |

Scheduler integration contract (internal, service-to-service):

- Base URL: `app.scheduler.base-url` (`SCHEDULER_BASE_URL`, default `http://localhost:8082`)
- Identity headers sent by web-backend: `X-User-Id`, `X-Username`, `X-User-Role`
- `POST /instances`, `GET /instances`, `GET /instances/{id}`, `DELETE /instances/{id}`
- Instance access proxy: `/instance/{instanceId}/**` is routed by gateway to scheduler; scheduler must verify ownership using identity headers and proxy to the target app
- Flag verification: web-backend calls `POST /instance/{instanceId}{verifyPath}` through scheduler with body `{"flag":"..."}`; response `{"passed":true|false}`

## Reserved - not implemented in this phase

| Method | Path | Owner | Description |
| --- | --- | --- | --- |
| POST | `/api/assistant/chat` | agent-service | Context-bound LLM Q&A with citations |
