# DE-Store architecture

## Decomposition

Services are bounded by what the business does, and each owns its data. There are no
shared tables and no cross-service joins; where one service needs another's data on the
read path it either keeps a projection (pricing's copy of customer tiers) or the graph
stitches it at query time.

| Service | Port | Database | Owns |
|---|---|---|---|
| eureka-server | 8761 | — | service registry |
| api-gateway | 8080 | — | routing, JWT, circuit breakers |
| apollo-router | 4000 | — | the composed graph |
| auth-service | 8081 | 5433 | users, roles, tokens |
| pricing-service | 8082 | 5434 | products, promotions, delivery charge |
| inventory-service | 8083 | 5435 | stock, reservations, transactions |
| finance-service | 8084 | 5436 | finance requests |
| notification-service | 8085 | 5437 | notifications |
| order-service | 8086 | 5438 | orders, saga state, order read model |
| fulfilment-service | 8087 | 5439 | shipments |
| client-service | 8088 | 5440 | customers, loyalty |
| analytics-service | 8089 | 5441 | sales rollups |
| finance-approval-automation | 9000 | — | external system simulator |

## Messaging

Kafka in KRaft mode, one broker, three partitions per topic, keyed by aggregate id so
ordering holds where it matters.

**Command topics** — addressed to one service, sent by the saga orchestrator:
`pricing.commands`, `inventory.commands`, `finance.commands`, `client.commands`,
`fulfilment.commands`.

**Event topics** — broadcast, whoever cares subscribes:
`order.events`, `pricing.events`, `inventory.events`, `finance.events`, `client.events`,
`fulfilment.events`.

Message types live in `common` (`com.destore.messaging`) so producer and consumer cannot
drift. One payload type per topic keeps deserialisation unambiguous: the consumer declares
the type per listener rather than trusting a type header on the wire.

Consumer groups:

| Group | Consumes | Purpose |
|---|---|---|
| `order-saga` | all five event topics | drives the saga |
| `order-view` | order, pricing, finance, client, fulfilment events | builds the order read model |
| `analytics-service` | order, fulfilment events | sales rollups |
| `notification-service` | inventory, order, finance, fulfilment events | notifications |
| `pricing-service` | client events | local tier projection |
| per-service | its own command topic | executes saga steps |

The projection groups are separate from the saga group on purpose: a projection can be
rebuilt or fall behind without touching the transaction.

## Purchase saga

```mermaid
sequenceDiagram
    participant C as Client
    participant O as order-service
    participant P as pricing
    participant I as inventory
    participant F as finance
    participant L as client-service
    participant S as fulfilment

    C->>O: POST /api/orders
    O-->>C: 202 accepted, saga started
    O->>P: QuotePrice
    P-->>O: PriceQuoted
    O->>I: ReserveStock
    I-->>O: StockReserved
    opt credit over £1,000
        O->>F: RequestFinance
        F-->>O: FinanceApproved
    end
    O->>I: ConfirmStock
    I-->>O: StockConfirmed
    O->>L: AwardPoints
    L-->>O: PointsAwarded
    O->>S: CreateShipment
    S-->>O: ShipmentCreated
    O->>O: order CONFIRMED
```

On failure the orchestrator walks the completed steps in reverse and issues the
compensating command for each, then waits: the order is only cancelled once every
compensation has been acknowledged. Compensating commands always reply, even when there was
nothing to undo, because silence would leave the saga waiting forever.

Reserve and confirm share one compensation. A reservation that is still pending is simply
dropped; one that was already confirmed is restocked. The release command decides which by
looking at the reservation's state, so the orchestrator does not have to.

## Stock arithmetic

Inventory keeps `quantity` and `reservedQuantity`, and every decision uses
`available = quantity - reserved`:

- **Reserve** raises `reserved`. Nothing leaves the shelf, but nobody else can have it.
- **Confirm** lowers both — the hold becomes a sale.
- **Release** lowers `reserved` only.
- **Release of a confirmed reservation** raises `quantity` back — a genuine restock.

Reservations expire after 15 minutes and a scheduler returns the units, so an abandoned
order cannot hold stock forever.

## Resilience

The system is asynchronous almost everywhere, which is itself the main resilience story: a
service that is down delays its saga step rather than failing the request. Two places are
synchronous and therefore guarded:

- **finance-service → Enabling system.** Circuit breaker with three retries and a 30-second
  time limiter, on its own bean so the Spring proxy actually applies them — annotations on a
  private method or a self-invocation are silently inert. The fallback declines: no answer
  from a credit system is never an approval.
- **gateway → services.** A circuit breaker per route, so a failing analytics service cannot
  take out order placement. Configured in code because the gateway pulls in
  spring-cloud-starter-circuitbreaker rather than the Resilience4j Spring Boot starter, and
  `resilience4j.*` properties are not bound by the former — leaving the default one-second
  time limiter that trips on nothing worse than a cold JVM.

Open circuits return 503 with the standard response envelope, so the console degrades
instead of hanging.

## Tracing

Micrometer Tracing with Brave, reporting to Zipkin. Trace context propagates over HTTP
headers and Kafka record headers, so a single trace covers gateway → order-service →
Kafka → pricing → Kafka → order-service. Log lines carry the trace and span ids through the
logging pattern in every service's `application.yml`.

## Security

Authentication is at the edge. The gateway validates the JWT and forwards the caller in
`X-User-Id`; services trust the network behind it, which is the usual prototype trade and
would be replaced by service-to-service auth (mTLS or token propagation) in production.
Passwords are BCrypt-hashed, secrets come from environment variables, and the Enabling
simulator sits outside the authenticated perimeter because it stands in for a third party.

## Deployment

One `docker compose up` brings up nine databases, Kafka, Zipkin, Eureka, ten services, the
gateway and the router. Every service image is a layered Spring Boot jar built by a
multi-stage Dockerfile, so a code change rebuilds one thin layer rather than the whole
image.

## Known limits

- One Kafka broker with replication factor 1 — fine for a prototype, not for production.
- `ddl-auto: update` rather than migrations; a real deployment wants Flyway or Liquibase.
- The saga orchestrator is a single writer per order but is not itself horizontally tested;
  the row locks are there for correctness under concurrent replies, not proven under load.
- Notifications are persisted, not sent — there is no mail server in the prototype.
