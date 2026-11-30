# ADR-0008: List payments by creation time

Status: accepted
Date: 2026-11-30

## Context

ADR-0007 added a lookup by the merchant's order reference. The other thing a merchant asks for is "what came in yesterday?": a daily check against its own books, or a look at the hour an incident happened. That needs a list by time, and it has to share the shape of the first one so a client learns one list, not two.

## Decision

1. `GET /payments` takes three optional filters: `externalReference`, `createdFrom` and `createdTo`. They combine: every one that is given must match.
2. At least one is required. A list of every payment, page after page, is not offered. Without a filter the answer is a 400 naming the field `filter`.
3. `createdFrom` is inclusive and `createdTo` is exclusive. Two ranges that meet at midnight then never count a payment twice and never miss one. The times are ISO-8601 instants (`2026-11-30T00:00:00Z`). A range whose end is not after its start is a 400, not an empty page: it is a mistake, not a quiet day.
4. Paging, ordering and the response are exactly those of ADR-0007: newest first, ties by id, `page` and `size`, `hasNext` and no total.
5. A malformed time is a 400 with the field name (`createdFrom`), not the 404 that JAX-RS gives a query parameter it cannot convert: it is the client's mistake, and the error format is the same everywhere.
6. One index serves the lists that have no reference: `payment (created_at DESC, id DESC)`. It matches the sort order, so a page is a short walk down the index. With a reference, the index from ADR-0007 is used.

## Why not

- Not a filter on status. Nobody asked for it, and the indexes would have to grow with it. It can be added when someone does.
- Not a time zone parameter. Instants are unambiguous; turning "yesterday" into two instants is the client's job.
- Not an open ended list. See 2.

## How it is tested

- `PaymentFilterTest` covers the rules of the filter: nothing given, any one part, an empty or reversed range, a reference that can never match.
- `PostgresPaymentRepositoryIT` checks the real query: start included, end excluded, newest first, and that a reference and a range have to match together. I made the end inclusive and watched it fail, and I allowed an empty range and watched the filter test fail.
- `PaymentResourceIT` covers the list by time, and the 400 for a bad time and for an empty range.
- The in-memory repository used by the unit tests applies the same rules, but it is a stand-in: the real boundaries are the ones the integration test checks against Postgres.

## Costs

- A page deep into a very large range costs more, as in ADR-0007: Postgres still walks past the skipped rows. Keyset paging is the next step if that ever matters.
- The new index is one more thing to maintain on every insert, about 40 MB per million payments by the numbers of the query review. I did not measure the date lists themselves in that review.
