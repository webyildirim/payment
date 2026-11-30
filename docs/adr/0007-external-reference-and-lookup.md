# ADR-0007: An external reference on the payment, and a lookup by it

Status: accepted
Date: 2026-11-30

## Context

A merchant knows its own order number. After a timeout or a crash it needs to answer "what happened to the payments for order ORD-1001?" without having kept our payment id. The 2024 version carried an `externalReference` for this. The rebuild dropped it, and with it the only way to find a payment from the merchant's side. The idempotency key does not fill the gap: it is one per attempt, and the merchant may not remember which attempt was the last one.

## Decision

1. `POST /payments` takes an optional `externalReference`, 1 to 100 printable ASCII characters (no spaces). It is stored on the payment, returned in every payment response, and part of the request fingerprint.
2. It is **not unique**. One order can have several attempts: a card was declined, the customer tried another one. A unique reference would turn the second attempt into an error, and a retry with a new idempotency key would look like a conflict.
3. `GET /payments?externalReference=ORD-1001&page=0&size=50` returns the payments with exactly that reference, newest first, ties by id so that paging does not repeat or skip a row. `size` is 1 to 100 (default 50), `page` starts at 0. The reference is required: it is the only filter there is.
4. The response is `items`, `page`, `size` and `hasNext`. There is no total. The service reads one row more than a page to know whether another page exists, which costs nothing, where a count would scan every match on every request.
5. Same idempotency key with a different reference, or with and without one, is the existing 422. The reference is part of what makes a request that request.
6. The fingerprint of a request **without** a reference is unchanged. The reference is appended to the hashed text only when present. A key stored before this change must still replay.
7. A partial index serves the lookup: `(external_reference, created_at DESC, id DESC) WHERE external_reference IS NOT NULL`. It matches the sort order, and it leaves out the payments that have no reference.

## Why not

- Not a unique reference, see 2. If a merchant wants "at most one successful payment per order", that is a rule over the status, and it belongs in a separate decision.
- Not offset-free (keyset) paging. The result for one order is a handful of rows, and `page` and `size` are what the 2024 backlog asked for. If a lookup ever returns thousands of rows, keyset paging on `(created_at, id)` is the next step.
- Not a free-text search. The match is exact and case sensitive: `ORD-1` does not find `ORD-10` or `ord-1`.

## How it is tested

- `PaymentTest` covers the allowed characters and the length limit.
- `PaymentServiceTest` covers the fingerprint rules, several attempts for one order, paging and `hasNext`. I removed the reference from the fingerprint and watched the key-reuse test fail, and asked the repository for exactly one page instead of one row more and watched the paging test fail.
- `PostgresPaymentRepositoryIT` stores payments out of order and checks newest first, page boundaries, exact matching and that two payments can share a reference.
- `PaymentResourceIT` covers create, lookup, paging, the empty page, and the 400 and 422 cases over HTTP.

## Costs

- The reference is stored as sent. A merchant that puts personal data in it has put it in our database. The README says what it is for.
- A merchant cannot list by date range yet (issue 13). This ADR does not decide that.
