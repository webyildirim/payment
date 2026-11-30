# ADR-0005: Idempotency keys live on the payment row

Status: accepted
Date: 2026-11-29

## Context

Networks drop responses. A client that sends "charge 49.90" and hears nothing back will send it again, and without protection the customer pays twice. The 2024 version accepted an optional UUID in the body for this, but did not check it against the rest of the request and had no protection against two requests arriving together.

## Decision

- `POST /payments` requires an `Idempotency-Key` header. No key, no payment (400).
- The key and a SHA-256 fingerprint of the request (amount, currency, card token) are stored on the payment row, with a unique index on the key.
- Same key, same request: we return the original payment with 200 and `Idempotent-Replayed: true`. Nothing new is created.
- Same key, different request: 422. That is a client bug and the service does not guess which request was meant.
- Concurrent requests with the same key are settled by the database, not by a lock in the JVM: the insert is `INSERT ... ON CONFLICT (idempotency_key) DO NOTHING`. The loser gets zero rows back, reads the winner and returns it. A failed insert would have aborted the whole transaction; this does not.

Why on the payment row and not in a separate idempotency table: the payment and its key are written in one statement. There is no window where one exists without the other, and no second table to clean up.

## How it is tested

- `PaymentServiceTest` covers replay, mismatch and the lost race with an in-memory repository.
- `PostgresPaymentRepositoryIT` holds one transaction open with the key inserted and checks that a second insert waits and then reports the key as taken.
- I reverted the race handling and the `ON CONFLICT` clause one at a time and watched those tests fail. The HTTP level concurrency test in `IdempotencyIT` stayed green both times: the window is too narrow to hit over HTTP. I kept it as a smoke test and wrote down why it is not the proof.

## What it does not do

- Keys never expire. A real service would keep them for a day or so and then let them go.
- Keys are global. Once there are authenticated clients, the unique index should be on (client, key).
- The replay returns the payment as it is now, not a byte for byte copy of the first response. A replay after the provider answered shows the new status. I think that is more useful to a client, and it is simpler.
