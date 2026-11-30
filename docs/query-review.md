# Query review

Every statement the service sends to Postgres, run through `EXPLAIN (ANALYZE, BUFFERS)` on a database that looks like a busy year, not like a test. Written on 2026-11-30 for issue 16, against the schema as of Liquibase `005`.

## What I measured on

- Postgres 16.11 in Docker, the schema applied by the service itself (all five changesets).
- 1,020,000 payments (360 MB with indexes) and 1,020,000 outbox rows (120 MB). Settled payments are `SUCCEEDED`, `DECLINED` or `REFUNDED`; 2,300 are `PENDING`, which is the live backlog.
- 30% of the payments carry an `externalReference`, about three attempts per order. One reference, `HOT-1`, has 20,000 payments, to see what a busy merchant costs.
- Then a provider outage: 200,000 more outbox rows pending and due.

The scripts are in [`docs/query-review/`](query-review). To repeat it: start a Postgres container, run the service once against it so Liquibase builds the schema, then `psql -f seed.sql`, `explain.sql` and `explain-outage.sql`.

## The statements

Times are `Execution Time` from `EXPLAIN ANALYZE`, warm cache, one run on a laptop. Read them as orders of magnitude, not as benchmarks.

| # | Statement | Served by | Time |
|---|---|---|---|
| 1 | `INSERT ... ON CONFLICT (idempotency_key) DO NOTHING`, new key | unique index `payment_idempotency_key_uq` | 0.6 ms |
| 1 | same, key already taken | same index, one conflicting tuple | 0.08 ms |
| 2 | find by idempotency key | `payment_idempotency_key_uq` | 0.04 ms |
| 3 | find by id (also what the relay does before settling) | `payment_pkey` | 0.08 ms |
| 4 | update status by id and version | `payment_pkey` | 0.4 ms |
| 5 | list by `externalReference`, an ordinary order | `payment_external_reference_idx`, already in sort order | 0.07 ms |
| 5 | same, the busy reference, first page of 50 | same index, stops after 51 rows | 0.3 ms |
| 5 | same, a reference that does not exist | same index | 0.05 ms |
| 5 | same, the busy reference, page 199 of size 100 | bitmap scan and sort of all 20,000 rows | 32 ms |
| 6 | enqueue (outbox insert) | none needed | 0.4 ms |
| 7 | claim due rows, batch of 20, 2,000 due | `payment_outbox_due_idx`, `LockRows`, then the primary key | 0.7 ms |
| 7 | claim, nothing due (what an idle poller runs every second) | `payment_outbox_due_idx`, stops at the first row | 0.2 ms |
| 7 | claim during the outage, 200,000 due | same index, still stops after 20 rows | 0.6 ms |
| 8 | mark done, retry or dead, by id | `payment_outbox_pkey` | 0.2 ms |
| 9 | count pending (the `payment.outbox.backlog` gauge), 2,300 pending | index only scan on `payment_outbox_due_idx` | 0.3 ms |
| 9 | same during the outage, 202,300 pending | parallel index only scan | 13 ms |

## What I found

**No index is missing.** Every statement the service runs is served by an index, and the point lookups stay under a millisecond at a million rows. I did not add a migration.

Three things worth knowing, none of them a bug:

1. **A deep page on a busy reference costs more.** Page 199 of the 20,000-row reference takes 32 ms because Postgres sorts all matches to skip 19,900 of them. It grows linearly with the offset. At the sizes a normal order has (a handful of rows) it is irrelevant. If a lookup ever returns tens of thousands of rows, the answer is keyset paging on `(created_at, id)`, which ADR-0007 already names as the next step. An index would not help here.
2. **The backlog gauge costs more exactly when things are bad.** Counting pending rows is cheap (0.3 ms) with a normal backlog and 13 ms with 200,000 pending, once per metrics scrape. At a 15 second scrape interval that is nothing. It would matter at millions of pending rows, and then estimating the count is better than counting it.
3. **`payment_outbox.payment_id` has a foreign key and no index.** Nothing reads the outbox by payment id today (the relay claims by `next_attempt_at` and settles by outbox `id`), so it costs nothing now. It will matter the day a job deletes payments or outbox rows: every delete of a payment would scan the 118 MB outbox table to check the key. The cleanup job that was added afterwards (ADR-0009) deletes only outbox rows, never payments, so it does not hit this, and it has its own index on `finished_at` for finished rows. A job that deleted payments would need an index on `payment_outbox.payment_id` first.

Sizes, for the record: `payment_idempotency_key_uq` is the biggest index at 113 MB, because the key is a long text. `payment_external_reference_idx` is 20 MB for the 30% of rows that have a reference. `payment_outbox_due_idx` is 5.6 MB even with 200,000 pending rows, which is what a partial index buys.

## What I did not measure

- Concurrency. These are single statements on a quiet database, not a load test. The outbox claim under several pollers is covered for correctness by `PostgresOutboxRepositoryIT`, not for throughput.
- Write throughput and autovacuum. `DONE` outbox rows now leave the table through the cleanup job (ADR-0009, index `payment_outbox_done_idx`), added after this review and not measured here; how the table behaves after months of churn is still open.
- A cold cache. Everything above ran on warm pages.
- Date-range lists. They were added after this review (issue 13, ADR-0008, index `payment_created_at_idx`) and are not measured here.
