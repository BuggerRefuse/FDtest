# FDtest API Contract (v2)

Base prefix: `/api`  
Auth header: `Authorization: Bearer <jwt>`  
Unified response: `{ "code": 0, "message": "ok", "data": ... }`  
Error codes: 400 validation, 401 unauthenticated, 403 forbidden, 404 not found, 409 conflict, 429 quota exceeded, 502 upstream error, 503 service unavailable.

DTO schemas live in `shared/schemas/`:

- `learning-event.schema.json`: unified learning/behavior event
- `scheduler-api.schema.json`: scheduler service DTOs
- `agent-api.schema.json`: agent-service request/response DTOs
- `algo-api.schema.json`: algo-service profile/report/recommendation DTOs

## Platform and auth

| Method | Path | Auth | Description |
| --- | --- | --- | --- |
| POST | `/api/auth/register` | public | Register a normal user |
| POST | `/api/auth/login` | public | Login, returns JWT and user view |
| GET | `/api/auth/me` | user | Current user profile |
| POST | `/api/auth/password` | user | Change own password |
| GET | `/api/platform/status` | public | Version, database/redis health, basic counts |
| GET | `/api/audit/logs?page=&size=&keyword=` | admin | Paged audit log query |
| GET | `/api/users?page=&size=` | admin | Legacy paged user list |

## Learning events and behavior logs

| Method | Path | Auth | Description |
| --- | --- | --- | --- |
| GET | `/api/logs?userId=&sceneId=&eventType=&result=&from=&to=&page=&size=` | user/admin | Paged unified learning event query. Normal users always see only their own events; admin may filter by `userId`. `from`/`to` accept ISO datetime or date (`YYYY-MM-DD`). |
| GET | `/api/agent/behavior-logs?sceneId=` | user | Agent-compatible behavior logs for current user, ascending by time. Returns `[{eventId,eventType,sceneId,payload,passed,result,submitTime,instanceId}]`. |
| GET | `/internal/behavior-logs?userId=&sceneId=` | authenticated | Agent fallback behavior log query; same item shape as `/api/agent/behavior-logs`. |
| POST | `/internal/agent-events` | internal/public on backend network | Write an agent event. Body uses agent-service shape: `{ts,type,userId,sceneId,...}` where `type` is `ai_chat`, `hint_use` or `agent_complete`. Remaining fields are stored as `payload`. |

Unified event fields: `eventId`, `userId`, `username`, `timestamp`, `eventType`, `sceneId`, `instanceId`, `payload`, `result`, `passed`, `source`.

- `eventType`: `challenge_submit`, `flag_success`, `ai_chat`, `hint_use`, `agent_complete`, `page_view`, `instance_launch`, `instance_release`
- `result`: `success`, `fail`, `info`
- Flag submission writes `challenge_submit` (`fail`) or `flag_success` (`success`) with the submitted payload, `passed`, and `instanceId`.
- Mock seed data is inserted on first startup when the `learning_event` table is empty. Disable with `MOCK_LEARNING_EVENTS_ENABLED=false`.

Example `GET /api/agent/behavior-logs?sceneId=sqli-java-spring` data item:

```json
{
  "eventId": "evt-1a2b3c4d5e6f7a8b",
  "eventType": "challenge_submit",
  "sceneId": "sqli-java-spring",
  "payload": "' OR '1'='1",
  "passed": false,
  "result": "fail",
  "submitTime": "2026-12-30T09:05:00",
  "instanceId": "inst-demo-tester"
}
```

## Challenge platform

| Method | Path | Auth | Description |
| --- | --- | --- | --- |
| GET | `/api/scenarios` | user | List scenarios discovered from `challenges/*/meta.json` with solved state |
| GET | `/api/scenarios/{sceneId}` | user | Scenario detail |
| POST | `/api/scenarios/{sceneId}/launch` | user | Launch a dedicated instance through scheduler |
| GET | `/api/instances` | user | List current user's instances |
| GET | `/api/instances/{instanceId}` | user | Query owned instance status |
| DELETE | `/api/instances/{instanceId}` | user | Release owned instance |
| POST | `/api/instances/{instanceId}/access` | user | Set `FD_SESSION` HttpOnly cookie (720 minutes) and return access URL |
| POST | `/api/scenarios/{sceneId}/submit` | user | Submit flag, call `/verify`, record progress and learning event |
| GET | `/api/progress` | user | Current user's progress summary |

## Admin APIs

| Method | Path | Auth | Description |
| --- | --- | --- | --- |
| GET | `/api/admin/users?keyword=&role=&enabled=&page=&size=` | admin | Filtered user list |
| PATCH | `/api/admin/users/{id}` | admin | Update `role` (`USER`/`ADMIN`), `enabled`, or `nickname`; cannot remove own admin access or the last admin |
| POST | `/api/admin/users/{id}/reset-password` | admin | Reset password, body `{ "newPassword": "..." }` (6-64 chars) |
| GET | `/api/admin/resources` | admin | Resource overview: DB/Redis health, user/event/audit counts, local instance status, scheduler stats and container usage |

## Scheduler service (internal, port 8082)

Base URL configured by `SCHEDULER_BASE_URL` (local `http://localhost:8082`, compose `http://scheduler:8082`).  
Identity headers sent by web-backend: `X-User-Id`, `X-Username`, `X-User-Role`.

| Method | Path | Auth | Description |
| --- | --- | --- | --- |
| POST | `/instances` | user | Create/reuse instance; body `{"scene_id":"..."}` |
| GET | `/instances` | user | List owned instances |
| GET | `/instances/stats` | admin role header | Instance/container resource statistics |
| GET | `/instances/{instanceId}` | owner | Query instance |
| DELETE | `/instances/{instanceId}` | owner | Release instance |
| ANY | `/instance/{instanceId}/**` | owner | Proxy to the scenario container; verifies `FD_SESSION` cookie/identity |

Scheduler responses use snake_case fields: `instance_id`, `scene_id`, `access_url`, `status`, `created_at`, `expires_at`.

## Gateway routes (port 8088)

| Incoming | Target |
| --- | --- |
| `/api/**` | web-backend `8080` (except assistant rewrite) |
| `/api/assistant/**` | rewrite to `/agent/**` on agent-service `8083` |
| `/agent/**` | agent-service `8083` |
| `/algo/**` | strip prefix `/algo` to algo-service `8084` |
| `/scheduler/**` | strip prefix `/scheduler` to scheduler `8082` |
| `/instance/**` | scheduler `8082` (instance proxy) |
| `/**` | web-backend `8080` static frontend fallback |

Gateway injects `X-User-Id`, `X-Username`, `X-User-Role` after JWT verification for protected paths.

## Agent service (port 8083, via gateway `/api/assistant/**`)

All request/response bodies use camelCase. Response envelope is `{code,message,data}`.

| Method | Path | Request | Response data |
| --- | --- | --- | --- |
| POST | `/api/assistant/chat` | `{sceneId, message, sessionId?}` | `{answer, toolCalls, hintLevel?, sessionId?}` |
| POST | `/api/assistant/hint` | `{sceneId, message?}` | `{sceneId, level, hintCount, hint, shouldComplete}` |
| POST | `/api/assistant/complete` | `{sceneId, force?}` | `{sceneId, hintCount, report, scorePenalty}` |
| GET | `/agent/health` | none | `{service, llmMode}` (direct on agent-service) |

`agent-service` reads logs from `/api/agent/behavior-logs?sceneId=` first, then `/internal/behavior-logs?userId=&sceneId=`. It posts events to `INTERNAL_EVENT_URL` (`http://backend:8080/internal/agent-events` in compose) when configured, otherwise appends to local `data/agent_events.jsonl`.

## Algo service (port 8084, via gateway `/algo/**`)

The repository now includes the full implementation: LLM/rule-fallback learning profile with Redis + MySQL cache, learning report, and SASRec (PyTorch) Top-K recommendation with profile reranking, explainable reasons and offline HR@K / NDCG@K metrics.

| Method | Path | Description |
| --- | --- | --- |
| GET | `/health` | Health check (includes `recommendation.loaded` status) |
| GET | `/recommendations?userId=&topK=` | Top-K recommendation list (SASRec + profile rerank + reasons) |
| GET | `/recommendations/{userId}` | Compat alias |
| GET | `/recommend/{userId}` | Requirement-document compat alias |
| GET | `/recommendations/metrics` | Offline evaluation metrics (HR@K / NDCG@K + popularity baseline) |
| POST | `/profile/build` | Build/refresh profile; body optional `{userId, force?}` |
| GET | `/profile/{userId}` | Learning profile |
| POST | `/profile/{userId}/refresh` | Force refresh profile |
| GET | `/profile/{userId}/stats` | Raw aggregated statistics used by profile |
| GET | `/profile/{userId}/prompt` | Rendered prompt (teaching/debug) |
| GET | `/report/{userId}` | Learning report (DTO + markdown) |

Response shapes: see `shared/schemas/algo-api.schema.json`. Through gateway these become `/algo/recommendations`, `/algo/report/{userId}`, etc.

## Mock data

When the database starts empty, `LearningEventSeeder` inserts demo events for `admin` and `tester01`, covering `page_view`, failed/passed SQLi submissions, `hint_use`, `ai_chat`, an XSS submission and `agent_complete`. This lets group member 3 test `/api/agent/behavior-logs` and group member 4 build profile/report/recommendation logic before real traffic exists.