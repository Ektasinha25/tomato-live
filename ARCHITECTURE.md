# Architecture

Tomato Live is one deployable Spring Boot monolith (Java 21, Spring Boot 4) with clear modules,
PostgreSQL for durable data and Redis for fast, short-lived data.

## Diagram

```mermaid
flowchart LR
    C[Customer app] -->|POST /api/orders| API
    R[Restaurant app] -->|POST /api/orders/:id/status| API
    D[Rider app] -->|POST /api/riders/:id/location every 5 s| API
    D -->|accept offer| API
    PAY[Payment provider] -->|signed webhook| API
    C -.->|SSE /api/orders/:id/track| API

    subgraph App[Spring Boot monolith]
        API[REST controllers + JWT security]
        ORD[order module<br/>state machine, idempotency]
        PAYM[payment module<br/>signature check, idempotent events]
        LOC[rider module<br/>location store, offline sweeper]
        DIS[dispatch module<br/>queue, worker, offers]
        TRK[tracking module<br/>SSE hub, ETA]
        API --> ORD
        API --> PAYM
        API --> LOC
        API --> TRK
        ORD -->|READY: push order id| Q
        Q --> DIS
        DIS -->|nearest riders| LOC
        DIS -->|create offer| ORD
        LOC -->|each ping| TRK
        ORD -->|status change| TRK
    end

    ORD --- PG[(PostgreSQL)]
    PAYM --- PG
    DIS --- PG
    LOC --- RD[(Redis)]
    DIS --- Q[(Redis list: dispatch:queue)]
```

**Order flow in words**

1. A customer creates an order (`Idempotency-Key` makes retries safe). Status `PLACED`.
2. The payment webhook marks it paid. The restaurant can only move it to `ACCEPTED` after that.
3. When the restaurant sets `READY`, the order id is pushed onto a Redis queue after the database commit.
   Dispatch never runs inside the HTTP request.
4. A background worker takes the order, finds the nearest free riders in the radius and creates an offer.
5. The rider accepts within 30 s. The order gets the rider. If the offer expires, the next rider is tried.
6. The rider's pings and every status change are pushed to the customer over SSE, with an ETA.

## Modules

| Module (package) | Responsibility |
|---|---|
| `auth` | register, login, JWT, roles (CUSTOMER, RESTAURANT, RIDER, ADMIN), one error format |
| `order` | order entity, state machine, who may do which change, idempotent creation |
| `rider` | location pings in Redis, offline detection, rider capacity |
| `restaurant` | restaurant pickup location |
| `dispatch` | queue, worker, offers, accept rules, concurrency safety |
| `tracking` | SSE endpoint, in-memory connection hub, ETA calculation |
| `payment` | webhook signature check, idempotent payment events, payment gate |
| `eval` | test helpers behind `EVAL_ENABLED` (create actors, simulate a payment) |
| `common` | error handling, geo maths, "run after commit" helper |

## Data model

PostgreSQL tables (created by Hibernate, `ddl-auto=update`):

| Table | Key columns |
|---|---|
| `users` | id, name, email (unique), password hash, roles, created_at |
| `rider_profiles` | rider user id, capacity (max active orders) |
| `restaurant_profiles` | restaurant user id, latitude, longitude |
| `orders` | id, customer_id, restaurant_id, rider_id (null until assigned), delivery lat/lng, total, status, idempotency_key, created_at, paid_at, paid_amount |
| `dispatch_offers` | id, order_id, rider_id, status (PENDING, ACCEPTED, EXPIRED), created_at, expires_at |
| `payment_events` | provider event id (primary key), order_id, amount, received_at |

Redis keys:

| Key | Type | Use |
|---|---|---|
| `riders:geo` | GEO set | latest position of every rider, for nearest-rider search |
| `riders:last_seen` | sorted set | last ping time; a rider silent for 60 s is offline |
| `dispatch:queue` | list | ids of orders waiting for dispatch |

Order states: `PLACED -> ACCEPTED -> READY -> PICKED_UP -> DELIVERED`, with `CANCELLED` allowed before pickup.

## How the hard requirements are met

- **Never two riders for one order / never over capacity:** every offer change takes database row locks in a fixed
  order (offer, then order, then rider). Open offers count against a rider's capacity. A second accept on an
  already-assigned order gets 409. Tested with 100 riders and 300 orders: zero double assignment.
- **Late accept:** the accept call compares the clock with the offer's `expires_at` itself, so a rider who accepts
  after the 30 s window gets 409 even if the worker has not expired the offer yet.
- **Idempotent order creation:** unique key per customer plus a row lock, so two parallel requests with the same
  `Idempotency-Key` return the same order.
- **Location writes scale:** one Redis GEO write plus one sorted-set write per ping, no database write.
  About 530 pings per second on a laptop.
- **Webhook safety:** HMAC-SHA256 over `<t>.<raw body>`, constant-time compare, a 300 s freshness window
  (stops replays of old requests) and the provider event id as primary key (stops replays of the same event).

## Trade-offs and known limits

| Choice | Why | Cost / limit |
|---|---|---|
| Monolith with modules | simplest to deploy and reason about in the time available | cannot scale parts separately |
| Redis list + `@Scheduled` worker for the queue | no extra infrastructure; the worker also re-scans every 2 s as a safety net | not a durable message broker; queue is lost if Redis loses data |
| Row locks for dispatch safety | simple and correct | rows are locked briefly; very high contention would need a different design |
| Redis GEO for riders | fast nearest search, cheap writes | positions are not kept as history |
| SSE for live tracking | one-way updates, works over plain HTTP | the connection registry lives in one app instance; two instances would need Redis pub/sub. Browsers' `EventSource` cannot send the token header |
| ETA = straight line at 20 km/h | easy to explain and always available | ignores roads and traffic |
| `ddl-auto=update` | no migration tooling to set up | production should use Flyway or Liquibase |
| Expired rider is not asked again; no decline endpoint | kept scope small | an order may wait for a different rider |
| Real restaurants cannot set their own location yet | eval helper places them | needs a profile endpoint |
| AI support (M7) not built | out of time | `/api/support/ask` does not exist yet |
