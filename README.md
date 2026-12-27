# Tomato Live

Order dispatch and live-tracking backend for a food-delivery city (India AI Open Contest, Round 2, Backend).
When food is READY, the nearest free rider is offered the order within seconds. No order goes to two riders,
no rider goes over capacity, and the customer sees the rider move live with an ETA.

- **Live deployment:** https://tomato-live-production-c0e46c5b.up.railway.app
- **API docs (Swagger):** https://tomato-live-production-c0e46c5b.up.railway.app/docs
- **Health:** https://tomato-live-production-c0e46c5b.up.railway.app/actuator/health
- **Design:** see [ARCHITECTURE.md](ARCHITECTURE.md). **Deploying:** see [DEPLOY_RAILWAY.md](DEPLOY_RAILWAY.md).

Stack: Java 21, Spring Boot 4, PostgreSQL, Redis, JWT, SSE, springdoc OpenAPI.

## Run it locally

You need Java 21, Docker and Git.

```bash
git clone https://github.com/Ektasinha25/tomato-live.git
cd tomato-live

# 1. configuration: copy the example and fill in DB_PASSWORD and JWT_SECRET
cp .env.example .env
# JWT_SECRET must be Base64:  openssl rand -base64 48

# 2. start Postgres (5432) and Redis (6379)
docker compose up -d

# 3. start the app (set the same values as environment variables)
export DB_PASSWORD=...  JWT_SECRET=...  EVAL_ENABLED=true     # PowerShell: $env:DB_PASSWORD="..."
./mvnw spring-boot:run
```

Open http://localhost:8080/docs. Run the tests with `./mvnw test`
(a few tests need a running database; the Redis tests run only when `TEST_REDIS_PORT` is set).

`.env.example` lists every setting with its default.

## Test logins

There are no fixed passwords. Create test users in either of two ways.

**1. Evaluation helper (also used by the evaluator).** It needs `EVAL_ENABLED=true` and needs no login:

```bash
curl -X POST https://tomato-live-production-c0e46c5b.up.railway.app/api/eval/actors \
  -H "Content-Type: application/json" \
  -d '{"riders":3,"restaurants":1,"customers":1,"near":{"lat":12.9716,"lng":77.5946},"rider_capacity":2}'
```

It returns ready-to-use JWTs: `{"riders":[{"id","token","capacity"}],"restaurants":[{"id","token"}],"customers":[{"id","token"}]}`
(plus our extra `admins` list when you ask for admins). Send a token as `Authorization: Bearer <token>`,
or paste it into **Authorize** in Swagger.

**2. Register and log in:** `POST /api/auth/register`, then `POST /api/auth/login`.

## Main endpoints

| Endpoint | Who | What |
|---|---|---|
| `POST /api/orders` (header `Idempotency-Key`) | customer | create an order |
| `GET /api/orders/{id}` | owner / admin | order with `id`, `status`, `total`, `paid`, `rider_id` |
| `POST /api/orders/{id}/status` | role rules | move the order along the state machine |
| `GET /api/orders/{id}/track` | customer / admin | live updates over SSE with an ETA |
| `POST /api/riders/{id}/location` | rider | location ping (every 5 s) |
| `GET /api/riders/{id}/offers` | rider | pending offers: `{"offers":[{"offer_id","order_id"}]}` |
| `POST /api/riders/{id}/offers/{offerId}/accept` | rider | accept an offer within 30 s |
| `POST /api/payments/webhook` | payment provider | signed webhook, header `X-Signature: t=<unix>,v1=<hex>` |
| `POST /api/eval/actors` | evaluator | create test users (needs `EVAL_ENABLED=true`) |

Every error uses one JSON format (`timestamp`, `status`, `error`, `message`, `path`, `fieldErrors`).

## Feature status

| Milestone | Status | Notes |
|---|---|---|
| M1 Auth and roles | Done | JWT, four roles, validation, one error format. Known small bugs: a password over 72 bytes returns 500 instead of 400; parallel duplicate registrations can return 500; email case is not normalised |
| M2 Order state machine | Done | PLACED, ACCEPTED, READY, PICKED_UP, DELIVERED, CANCELLED; idempotent creation, also under a race |
| M3 Rider locations | Done | Redis GEO, 60 s silent = offline |
| M4 Dispatch | Done | queue and worker, nearest rider, 30 s offers, no double assignment in a 100-rider / 300-order run |
| M5 Live tracking | Done | SSE with `snapshot`, `location` and `status` events and an ETA |
| M6 Payments | Done | HMAC signature, 300 s window, duplicate events answered `duplicate`, bad signature 401, order cannot be ACCEPTED before payment |
| M7 AI support | **Not done** | `POST /api/support/ask` does not exist yet |
| G1 dispatch race tests as Java tests | Not done | the race was checked with a script, not committed |
| G2 simulator script | Not done | |
| Bonus (batching, surge, rate limiting) | Not done | |

Known limits are listed in [ARCHITECTURE.md](ARCHITECTURE.md) under "Trade-offs and known limits".
A repeated webhook event id returns 200 `duplicate` (not an error) so provider retries stop.

## AI usage log

I built this project myself and used an AI coding assistant (Claude Code) as a helper. In the interest of being
open about it:

- **Used for:** explaining unfamiliar Spring/Redis/Postgres concepts; reviewing code I wrote; writing and running
  scripts that load-tested dispatch and tracking; drafting the milestone explanations and the deployment guide
  (`DEPLOY_RAILWAY.md`); drafting this README and `ARCHITECTURE.md`; the `Dockerfile`.
- **Not used for:** choosing the requirements; the final decision on design trade-offs; deploying (I did the
  Railway setup and checked the live URL).
- **Checked by hand:** the code builds with `./mvnw package`, the unit tests pass, and the live deployment was
  checked on `/actuator/health` and `/docs`.
- **Needs your edit:** change this section so it describes exactly how you used AI.

## Repository layout

```
src/main/java/com/tomato/live/
  auth/  order/  rider/  restaurant/  dispatch/  tracking/  payment/  eval/  common/
Dockerfile             production image (used by Railway)
docker-compose.yml     local Postgres and Redis
.env.example           every setting with defaults
```
