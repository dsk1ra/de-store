# ADR 1 — Kafka over RabbitMQ

**Status:** accepted
**Context:** the event backbone was RabbitMQ first; both were built and run side by side
before choosing.

## Context

The first implementation used RabbitMQ topic exchanges: `low_stock_exchange` with routing
keys like `inventory.low_stock`, and a queue per consumer. It worked, and for the original
coursework scope it was the lighter option — smart broker, dumb consumer, easy to reason
about, trivial to run in Docker.

Two things pushed against it as the system grew past a single low-stock notification.

**Consumers started needing the same events at different speeds.** Inventory, finance,
notification and analytics all care about order events, but analytics is a batch-shaped
workload and notification is latency-sensitive. With AMQP that means fanning out to a queue
per consumer and accepting that a slow consumer's queue grows unbounded in the broker.

**We wanted the event history, not just delivery.** Once a message is acknowledged in
RabbitMQ it is gone. Rebuilding a read model then means replaying from somewhere else, and
"somewhere else" would have to be a table we maintain by hand.

## Decision

Kafka, in KRaft mode (no ZooKeeper), as the only broker. RabbitMQ removed rather than kept
alongside — two brokers is two things to operate, monitor and explain.

## Consequences

**What it bought us**

- Independent consumer offsets. Analytics can lag by minutes without affecting anything.
- Disk retention as a built-in audit trail: the order event log *is* the record of what
  happened, with no extra table.
- Rebuildable projections. `order_view` and the analytics rollups are derived state; reset
  the group's offsets and they rebuild from the log. This is what makes the CQRS read side
  safe to change.
- Ordering per aggregate for free, by keying on order id.

**What it cost**

- More operational weight than RabbitMQ: partitions, consumer groups and offsets are
  concepts the team has to hold.
- No competing-consumer semantics without partition planning; parallelism is bounded by
  partition count, not consumer count.
- Routing is dumber. There is no equivalent of a topic exchange's pattern matching, so
  consumers filter on an event's type field instead.

## Notes

The trade actually made is *smart broker* for *replayable log*. For a system whose read
models are derived from events, the log is worth more than the routing.
