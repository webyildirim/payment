-- Steady state: EXPLAIN (ANALYZE, BUFFERS) for every statement the service runs. Writes run inside a transaction that is rolled back.
\set ON_ERROR_STOP on
\pset pager off
SELECT id AS pid, idempotency_key AS pkey, version AS pver FROM payment WHERE status='SUCCEEDED' AND external_reference IS NOT NULL AND external_reference <> 'HOT-1' OFFSET 100000 LIMIT 1 \gset
SELECT external_reference AS pref FROM payment WHERE id = :'pid' \gset
SELECT id AS oid FROM payment_outbox WHERE status='PENDING' ORDER BY id LIMIT 1 \gset
\echo '=== Q1a payment: INSERT ... ON CONFLICT DO NOTHING, new key'
BEGIN;
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) INSERT INTO payment (id, amount, currency, payment_method_token, external_reference, status, provider_reference, failure_reason, idempotency_key, request_fingerprint, created_at, updated_at, version)
VALUES (gen_random_uuid(), 10, 'EUR', 'tok', 'ORD-NEW', 'PENDING', NULL, NULL, 'brand-new-key', 'fp', now(), now(), 0) ON CONFLICT (idempotency_key) DO NOTHING;
ROLLBACK;
\echo '=== Q1b payment: INSERT ... ON CONFLICT DO NOTHING, key already taken'
BEGIN;
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) INSERT INTO payment (id, amount, currency, payment_method_token, external_reference, status, provider_reference, failure_reason, idempotency_key, request_fingerprint, created_at, updated_at, version)
VALUES (gen_random_uuid(), 10, 'EUR', 'tok', 'ORD-NEW', 'PENDING', NULL, NULL, :'pkey', 'fp', now(), now(), 0) ON CONFLICT (idempotency_key) DO NOTHING;
ROLLBACK;
\echo '=== Q2 payment: find by idempotency key'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) SELECT * FROM payment WHERE idempotency_key = :'pkey' LIMIT 1;
\echo '=== Q3 payment: find by id (also the relay loading the payment)'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) SELECT * FROM payment WHERE id = :'pid';
\echo '=== Q4 payment: update status by id and version'
BEGIN;
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) UPDATE payment SET status = 'SUCCEEDED', provider_reference = 'x', updated_at = now(), version = version + 1 WHERE id = :'pid' AND version = :pver;
ROLLBACK;
\echo '=== Q5a payment: list by external reference, an ordinary order (about 3 attempts), page 0 size 50'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) SELECT * FROM payment WHERE external_reference = :'pref' ORDER BY created_at DESC, id DESC OFFSET 0 LIMIT 51;
\echo '=== Q5b payment: list by external reference, one very busy reference (20,000 rows), page 0 size 50'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) SELECT * FROM payment WHERE external_reference = 'HOT-1' ORDER BY created_at DESC, id DESC OFFSET 0 LIMIT 51;
\echo '=== Q5c payment: same busy reference, deep page 199 size 100 (offset 19,900)'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) SELECT * FROM payment WHERE external_reference = 'HOT-1' ORDER BY created_at DESC, id DESC OFFSET 19900 LIMIT 101;
\echo '=== Q5d payment: reference that does not exist'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) SELECT * FROM payment WHERE external_reference = 'NO-SUCH-ORDER' ORDER BY created_at DESC, id DESC OFFSET 0 LIMIT 51;
\echo '=== Q6 outbox: enqueue (insert)'
BEGIN;
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) INSERT INTO payment_outbox (payment_id, operation, next_attempt_at, created_at) VALUES (:'pid', 'CHARGE', now(), now());
ROLLBACK;
\echo '=== Q7a outbox: claimDue, steady state (2,300 pending, 2,000 due), batch 20'
BEGIN;
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) UPDATE payment_outbox SET locked_until = now() + interval '30 seconds'
 WHERE id IN (SELECT id FROM payment_outbox WHERE status = 'PENDING' AND next_attempt_at <= now() AND (locked_until IS NULL OR locked_until <= now()) ORDER BY next_attempt_at LIMIT 20 FOR UPDATE SKIP LOCKED)
RETURNING id, payment_id, operation, attempts;
ROLLBACK;
\echo '=== Q7b outbox: claimDue when nothing is due (what an idle poller runs every second)'
BEGIN;
UPDATE payment_outbox SET next_attempt_at = now() + interval '1 hour' WHERE status = 'PENDING';
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) UPDATE payment_outbox SET locked_until = now() + interval '30 seconds'
 WHERE id IN (SELECT id FROM payment_outbox WHERE status = 'PENDING' AND next_attempt_at <= now() AND (locked_until IS NULL OR locked_until <= now()) ORDER BY next_attempt_at LIMIT 20 FOR UPDATE SKIP LOCKED)
RETURNING id, payment_id, operation, attempts;
ROLLBACK;
\echo '=== Q8 outbox: markDone / scheduleRetry / markDead by id'
BEGIN;
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) UPDATE payment_outbox SET status = 'DONE', finished_at = now(), locked_until = NULL WHERE id = :oid;
ROLLBACK;
\echo '=== Q9a outbox: countPending (the metrics gauge), 2,300 pending'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) SELECT count(*) FROM payment_outbox WHERE status = 'PENDING';
