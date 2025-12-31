# DE-Store

Distributed store management system for a nationwide retail chain, built as an
event-driven microservices platform: ten Spring Boot services on a Kafka event log,
an orchestrated saga for distributed transactions, CQRS read models, and a federated
GraphQL graph over the whole estate.

Built for SET10101 Software Architecture at Edinburgh Napier University, then carried
past the coursework scope.

## Demo

A walkthrough of all eight console pages: the circuit breaker board, pricing with a
three-for-two applied, stock and reorder thresholds, an order followed step by step
through the saga — then the same order with no delivery address, so it fails at the last
step and compensates everything it had already done — shipments, loyalty tiers, finance
approval through the external Enabling system, and one federated GraphQL query.

[![The saga compensating a failed order](docs/demo-poster.png)](https://github.com/dsk1ra/de-store/raw/main/docs/demo.mp4)

Recorded by `scripts/demo/record-demo.mjs` against a live stack — see [Running it](#running-it).

## What it does

| Business requirement | Where it lives |
|---|---|
| Price control and promotions (BOGOF, 3-for-2, free delivery) | `pricing-service` |
| Delivery charge | `pricing-service` — it prices the basket, not the goods |
| Inventory control, reservations, low-stock reordering | `inventory-service` |
| Orders and distributed transactions | `order-service` (saga orchestrator) |
| Delivery and shipment tracking | `fulfilment-service` |
| Loyalty cards, points and tiers | `client-service` |
| Finance approval, incl. the external "Enabling" system | `finance-service`, `finance-approval-automation` |
| Reports and analysis | `analytics-service` |
| Notifications | `notification-service` |

## Architecture

```mermaid
flowchart TB
    Web[Web console] --> GW[API gateway :8080]
    Web --> RT[Apollo Router :4000]

    GW --> AUTH[auth :8081]
    GW --> ORD[order :8086]
    RT -.subgraphs.-> PRI & INV & ORD & CLI & FUL & FIN & ANA

    ORD -->|commands| K[(Kafka)]
    K -->|commands| PRI[pricing :8082]
    K -->|commands| INV[inventory :8083]
    K -->|commands| FIN[finance :8084]
    K -->|commands| CLI[client :8088]
    K -->|commands| FUL[fulfilment :8087]

    PRI & INV & FIN & CLI & FUL -->|events| K
    K -->|events| ORD
    K -->|events| ANA[analytics :8089]
    K -->|events| NOT[notification :8085]

    FIN -->|HTTP + circuit breaker| ENA[Enabling simulator :9000]
```

Every service owns its own PostgreSQL database. Services never call each other
synchronously except at one deliberate boundary: the external finance system, which is
why that is the one call wrapped in a circuit breaker.

### The purchase saga

`order-service` orchestrates. Each step is a command on the owning service's topic and a
reply on its event topic; nothing blocks.

| # | Step | Compensation |
|---|---|---|
| 1 | Quote price (incl. promotions and delivery) | — nothing was changed |
| 2 | Reserve stock | Release the reservation |
| 3 | Finance approval — credit orders over £1,000 only | Cancel the finance request |
| 4 | Confirm the reservation | Restock (handled by the same release command) |
| 5 | Award loyalty points | Reverse the points |
| 6 | Create the shipment | Cancel the shipment |

A failure at any step compensates the completed steps in reverse and cancels the order.
A step with no reply within 30 seconds is swept up and treated as a failure, so a service
that never answers costs a delay, not stuck stock.

### CQRS

The write model (`orders`, `order_items`, `saga_instances`, `saga_steps`) is never
queried. Two projections consume the same event log in their own consumer groups:

- `order_view` in order-service — one denormalised row per order, joined from six topics.
- `product_sales_daily` / `store_sales_daily` in analytics-service — the reporting rollups.

Resetting a consumer group's offsets rebuilds a projection from Kafka's retained log.

### Federated graph

Each service publishes its own subgraph schema and owns the part of the graph it has data
for. `rover` composes them into `graph/supergraph.graphql`, which the Apollo Router serves
on one endpoint:

- `Product` — owned by pricing; inventory adds stock levels, analytics adds sales.
- `Customer` — owned by client-service; order-service adds their orders.
- `Order` — owned by order-service; fulfilment adds the shipment, finance the credit request.

## Running it

```bash
./scripts/build-all.sh                          # or: mvn -DskipTests package
docker compose -f docker/docker-compose.yml up -d --build
```

Then:

| | |
|---|---|
| Web console | http://localhost:8000 |
| API gateway | http://localhost:8080 |
| Federated graph | http://localhost:4000/graphql |
| Eureka | http://localhost:8761 |
| Zipkin | http://localhost:9411 |

Default logins: `admin` / `Admin123!`, `store.manager1` / `Password123!`.

An empty estate is a dull one. To fill it with a catalogue, four stores, a customer book
and some order history:

```bash
./scripts/seed-demo.sh              # catalogue, stores, customers, promotions, 40 orders
./scripts/seed-demo.sh --orders 0   # reference data only
```

It is safe to re-run — anything already there is left alone.

## On Kubernetes

Compose runs the estate on one machine. The same estate on a cluster, from a clean
checkout:

```bash
./deploy/up.sh                                  # images, kind cluster, images into the node
terraform -chdir=deploy/terraform init
terraform -chdir=deploy/terraform apply         # namespace, ingress controller, 52 objects
```

The console is then at http://localhost:8080/login.html and everything the browser calls
is same-origin behind one ingress. `apply` waits until every pod is ready, so a green
apply means the saga will run:

```bash
GATEWAY_URL=http://localhost:8080 GRAPH_URL=http://localhost:8080 DIRECT_HEALTH=0 \
  ./scripts/smoke-test.sh --compensate
```

Almost none of the application changed. The supergraph already names its subgraphs
`http://pricing-service:8082/graphql` and the gateway already takes
`INVENTORY_SERVICE_URL=http://inventory-service:8083`, so a Kubernetes Service per
compose service is most of the port. The exception is one line of Spring Security:
auth-service permitted only `/auth/**`, so a health probe got a 403 and Kubernetes
restarted a service that was working. Twelve services differ by port, database and a few
environment variables, so there is one Deployment template ranging over `values.yaml`
rather than twelve copies of it.

Terraform owns the namespace, the ingress controller and the chart — identical on kind,
EKS and GKE. `up.sh` owns the cluster and the images, which is what a cluster module and
a container registry replace. Moving to EKS is two variables. The details, and what was
deliberately left single-node, are in [deploy/README.md](deploy/README.md) and
[ADR 5](docs/adr/0005-kubernetes-deployment.md).

## Checking it works

To re-record the demo after a change:

```bash
cd scripts/demo && npm install && npm run record   # writes docs/demo.webm and docs/demo.mp4
```

```bash
mvn test                        # unit tests: promotions, delivery, loyalty, saga compensation
./scripts/smoke-test.sh             # an order that completes
./scripts/smoke-test.sh --fail-path # an order that fails before anything is held
./scripts/smoke-test.sh --compensate # an order that fails at the last step, and unwinds
```

The `--compensate` run is the interesting one: it confirms stock and awards points, then
fails at the shipment and checks that both are undone.

## Layout

```
common/                       shared DTOs, exceptions, JWT, Kafka message contracts
eureka-server/                service discovery
api-gateway/                  routing, JWT, per-route circuit breakers
auth-service/                 users, roles, JWT issuing
pricing-service/              products, promotions, delivery charge, price quotes
inventory-service/            stock, reservations, low-stock events
order-service/                order aggregate, saga orchestrator, order read model
fulfilment-service/           shipments and their lifecycle
client-service/               customers, loyalty points and tiers
analytics-service/            sales and store performance rollups
notification-service/         notifications built from events
finance-service/              finance requests, external system integration
finance-approval-automation/  the external "Enabling" system, simulated
graph/                        supergraph composition config and the composed schema
web/                          static console
deploy/                       Helm chart, Terraform root, kind cluster config
docs/                         architecture notes and decision records
```

## Docs

- [Architecture](docs/architecture.md)
- [ADR 1 — Kafka over RabbitMQ](docs/adr/0001-kafka-over-rabbitmq.md)
- [ADR 2 — Orchestrated saga](docs/adr/0002-orchestrated-saga.md)
- [ADR 3 — CQRS read models](docs/adr/0003-cqrs-read-models.md)
- [ADR 4 — GraphQL federation](docs/adr/0004-graphql-federation.md)
- [ADR 5 — Kubernetes deployment](docs/adr/0005-kubernetes-deployment.md)
- [Deploying on Kubernetes](deploy/README.md)
