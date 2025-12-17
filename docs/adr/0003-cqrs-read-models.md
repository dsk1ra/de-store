# ADR 3 — CQRS read models

**Status:** accepted

## Context

An order's write model is normalised across `orders`, `order_items`, `saga_instances` and
`saga_steps`, and the interesting parts of "an order" live in other services entirely:
the customer's name and tier in client-service, the shipment in fulfilment, the credit
decision in finance.

Rendering one order list therefore meant either a fan-out of synchronous calls per row, or
a join across databases that database-per-service exists to prevent.

## Decision

Separate read models, built by consuming the same events the saga already emits.

- `order_view` — one denormalised row per order: totals, items as JSON, customer name and
  tier, finance status, shipment status and tracking, points awarded.
- `product_sales_daily` and `store_sales_daily` in analytics-service — reporting rollups.

Queries — REST and GraphQL alike — read only these. `OrderService.getOrder` goes to
`order_view`, never to `orders`.

## Consequences

- Query cost is one indexed row read, whatever the order touched.
- Read and write sides scale independently, and the projection runs in its own consumer
  group so it lags rather than blocks the saga.
- The read model is eventually consistent. The order API answers 202 with "saga started",
  and the console waits a beat before refreshing. Anything needing certainty reads the
  saga state instead.
- Events for one order arrive from six topics in no guaranteed cross-topic order, so every
  projection write is an upsert that fills in only the fields it owns. A stub row is
  created by whichever event lands first.
- Projections are rebuildable from Kafka's retained log, which is what makes it safe to add
  a column later.
