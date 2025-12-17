# ADR 4 — GraphQL federation across the services

**Status:** accepted

## Context

The console needs a product with its price, its stock and how well it is selling — three
services. It needs a customer with their tier and their orders — two more. Over REST that
is a request per service and a join in JavaScript, repeated in every page.

The alternatives:

- **A REST aggregation endpoint per view.** Fast to write, but the gateway grows a method
  per screen and starts owning business knowledge it should not have.
- **A single GraphQL server in front of everything.** One schema, but one team's file that
  every service change has to pass through, and it needs a client to every service.
- **Federation.** Each service publishes the part of the schema it owns; a router composes
  them.

## Decision

Apollo Federation v2. Each service is a subgraph (Spring GraphQL + federation-jvm), and the
Apollo Router serves the composed supergraph on one endpoint.

Entity ownership follows data ownership:

| Entity | Owner | Contributors |
|---|---|---|
| `Product` (key `productCode`) | pricing — name, price, promotions | inventory — stock; analytics — units sold, revenue |
| `Customer` (key `customerId`) | client — name, tier, points | order — their orders |
| `Order` (key `orderId`) | order — the read model | fulfilment — shipment; finance — credit request |

## Consequences

- One request answers what took five, and no aggregation code lives in the gateway.
- Schema ownership stays with the service that owns the data: adding a field to `Product`
  in analytics needs no change anywhere else.
- Composition is a build step, not a runtime discovery: `scripts/compose-supergraph.sh`
  runs `rover` over the checked-in schema files and writes `graph/supergraph.graphql`,
  which is committed so the router starts without a schema registry. An incompatible schema
  change fails composition instead of failing in production.
- Another moving part to run — the router is a separate container.
- Entity resolution needs the returned object's class mapped to its GraphQL type where the
  names differ (inventory returns `Inventory` for `Product`, order returns `OrderView` for
  `Order`). That mapping is registered on the federation schema factory in each subgraph;
  without it `_entities` fails to resolve the union at runtime.
- Queries go through the read models, so the graph inherits their eventual consistency.
