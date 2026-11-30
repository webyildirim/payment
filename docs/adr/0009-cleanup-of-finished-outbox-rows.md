# ADR-0009: Cleanup of finished outbox rows

Status: accepted
Date: 2026-11-30

## Context

ADR-0006 keeps every outbox task after it is done, and lists the table growing as a cost. The query review (2026-11-30) put a number on it: a million payments is a 120 MB outbox table, and it only ever grows. It also found that nothing could delete rows efficiently: the table has no index on the finish time.

## Decision

1. A job deletes outbox tasks with status `DONE` that finished more than `payment.cleanup.outbox-retention` ago (default 30 days). It runs every `payment.cleanup.interval` (default one hour), in batches of `payment.cleanup.batch-size` (default 1000), each batch in its own short transaction, until a batch comes back short.
2. Tasks with status `DEAD` are **never** deleted. The relay gave up on them and the payment stays waiting; someone has to look. Tasks still `PENDING` are not touched either.
3. The delete takes the oldest rows first and uses `FOR UPDATE SKIP LOCKED`, like the claim. Several replicas can run the job at the same time and step over each other's rows.
4. A partial index `payment_outbox (finished_at) WHERE status = 'DONE'` serves the delete. It is small for the same reason the poller's index is: it holds only the rows that matter.
5. The number of deleted rows is a counter, `payment.outbox.cleaned`.

## What the cleanup must not break

A finished task is only a receipt. The payment row holds the outcome and the idempotency key (ADR-0005), so deleting the task changes neither. `OutboxCleanupIT` shows it over HTTP: after the cleanup the payment is still `SUCCEEDED`, and the same request with the same key still gets the original payment back with `Idempotent-Replayed: true`, not a second charge.

## Why not

- **Not expiring idempotency keys.** The README listed that as missing. I decided against it: the key lives on the payment row, and a key that expires lets a client that retries late charge twice. A key that lives as long as the payment costs 113 MB per million payments (query review). If that ever matters, the answer is archiving old payments as a whole, which is its own decision.
- **Not deleting dead tasks after a while.** They are the only record that money may have moved without us knowing. A metric (`payment.outbox.dead`) tells you they exist; deleting them quietly would hide it.
- **Not a database partition or a cron job outside the service.** One table of receipts does not need either, and a job in the service goes through the same transactions and tests as everything else.
- **Not the 2024 idea of an archive endpoint with masking.** The service stores no personal data (a token, an amount, a currency, an optional order reference), so there is nothing to mask, and nothing a client would archive that the cleanup does not already handle.

## How it is tested

- `OutboxCleanupTest`: the cutoff is now minus the retention, batches repeat until one comes back short, and the counter. I made it stop after one batch and watched two tests fail.
- `PostgresOutboxRepositoryIT` runs the real SQL: only finished tasks older than the cutoff go, one finished exactly at the cutoff stays, and so do dead and pending ones; the limit and the oldest-first order hold. I removed the status condition and watched the first test fail.
- `OutboxCleanupIT`: the payment, its status and its idempotency key survive, and a task that is still waiting for the provider survives.

## Costs

- A job that deletes is a job that can be wrong. The retention is long (30 days) and every rule above has a test that fails when it is broken, but a deleted row does not come back.
- The first run on a table that has grown for a year deletes a lot of rows in many batches. One hour between runs and 1000 rows per batch keeps each transaction short; it does not make the first run fast.
- Done rows older than the retention are gone: the outbox is not a long term audit trail. The payment row is.
