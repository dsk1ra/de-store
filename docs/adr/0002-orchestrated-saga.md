# ADR 2 — An orchestrated saga, not choreography

**Status:** accepted

## Context

Placing an order touches five services: pricing, inventory, finance, client services and
fulfilment. There is no distributed transaction across five databases, so partial failure
has to be handled explicitly — stock reserved for an order that later fails is stock that
never sells.

Two shapes were considered.

**Choreography.** Each service listens for the previous service's event and reacts. No
coordinator, minimal coupling. But the flow only exists as an emergent property of who
listens to what: no single place says what a purchase *is*, and answering "why was this
order cancelled?" means reading five services' logs. Compensation is worse — every service
would need to know what to undo when something two hops away fails.

**Orchestration.** One service owns the sequence and issues commands.

## Decision

Orchestration, in `order-service`. Saga state is persisted (`saga_instances`,
`saga_steps`), so it survives a restart of the orchestrator; each step is a command on the
owning service's topic with the reply on its event topic.

## Consequences

- The flow is readable in one file, and the step history is queryable per order at
  `GET /api/orders/{id}/saga` — which is also what the console's timeline view shows.
- Compensation is a single reverse walk over the completed steps. Services only need to
  know how to undo their own work, never anyone else's.
- The orchestrator is a busier component and a coupling point: adding a step means
  changing it. Accepted deliberately — that centralisation is the point.
- Replies arrive on five topics and therefore five listener threads, so saga rows are
  loaded `FOR UPDATE`. Without the row lock two replies can interleave and lose a step
  transition or a compensation-counter decrement.
- A step with no reply is not a failure the system can detect by waiting alone, so a
  sweeper compensates sagas stuck on a step past 30 seconds.

## Compensation is not rollback

Once stock is confirmed, the compensation for it is a restock, not an undo — the same
release command handles both cases by looking at the reservation's state. Points already
awarded are reversed with a second, negative loyalty transaction rather than by deleting
the first. The history stays truthful about what happened.
