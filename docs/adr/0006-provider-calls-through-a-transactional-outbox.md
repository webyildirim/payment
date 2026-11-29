# ADR-0006: Provider calls go through a transactional outbox

Status: accepted
Date: 2026-11-29

## Context

Creating a payment means two writes in two systems: our database and the provider. There is no transaction that spans both. Every order of doing them has a failure in the middle:

- Save, then call the provider inside the same request: if the process dies after the provider charged but before we stored the answer, the customer is charged and we think the payment is pending forever. If we hold a database transaction open during the call, a slow provider eats the connection pool.
- Call, then save: if the save fails, the customer is charged and we have no record at all.

The 2024 version called the provider in the request thread and hoped.

## Decision

1. `POST /payments` writes the payment and a `CHARGE` row in `payment_outbox` in one transaction, and returns `PENDING`. It never talks to the provider.
2. A poller claims due rows with `UPDATE ... WHERE id IN (SELECT ... FOR UPDATE SKIP LOCKED) RETURNING ...` and sets a lease (`locked_until`). Several replicas can poll at once; they skip each other's rows.
3. The provider call runs with no transaction open. Our payment id is the provider's idempotency reference.
4. The answer is written in a second short transaction: the payment moves to `SUCCEEDED` or `DECLINED` and the row is marked `DONE`.
5. If the provider does not answer (timeout, 5xx), we do not know whether money moved. That is not a decline. The row is retried with exponential backoff (2 s, doubling, capped at 5 minutes). After 10 attempts it is marked `DEAD`, the payment stays `PENDING`, a warning is logged and `payment_outbox_dead_total` goes up. Someone has to check with the provider.
6. If the process dies anywhere in between, the lease runs out and another poller picks the row up. It calls the provider again with the same id and gets the same answer. If the payment was already settled by then, the row is closed without touching the payment.

## Why not

- Not Kafka or another broker: one table and one query do the job at this size, and they share the payment's transaction for free. A broker would need its own outbox to be safe anyway.
- Not a FAILED status: see point 5. Calling an unknown outcome "failed" is how a customer gets charged for a payment the merchant believes did not happen.

## How it is tested

- `OutboxRelayTest` covers approve, decline, no answer, backoff, dead letter, a settled payment showing up again, and one task failing without stopping the rest.
- `PostgresOutboxRepositoryIT` holds one claim open and checks that a second claim skips those rows instead of waiting. With `SKIP LOCKED` removed, the second poller blocks and the test fails after 5 seconds. I ran that once to make sure.
- `OutboxFlowIT` runs the whole path over HTTP against the sandbox provider.

## Costs

- The client sees `PENDING` first and has to read the payment again. A webhook to the merchant would be the next step; it is not built.
- Done rows stay in the table. A real deployment needs a cleanup job.
- The poller queries every second per replica. On an idle system that is one cheap indexed query (partial index on pending rows).
