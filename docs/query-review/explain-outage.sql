-- Provider outage: 200,000 more rows pending and due. Run after explain.sql. Also prints index sizes.
\set ON_ERROR_STOP on
\pset pager off
\echo '=== Q7b (redo) idle poller: 2,300 pending but none due; committed and vacuumed first'
UPDATE payment_outbox SET next_attempt_at = now() + interval '1 hour' WHERE status = 'PENDING';
VACUUM (ANALYZE) payment_outbox;
BEGIN;
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) UPDATE payment_outbox SET locked_until = now() + interval '30 seconds'
 WHERE id IN (SELECT id FROM payment_outbox WHERE status = 'PENDING' AND next_attempt_at <= now() AND (locked_until IS NULL OR locked_until <= now()) ORDER BY next_attempt_at LIMIT 20 FOR UPDATE SKIP LOCKED)
RETURNING id, payment_id, operation, attempts;
ROLLBACK;
\echo '=== Q9a (redo) countPending after vacuum, 2,300 pending'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) SELECT count(*) FROM payment_outbox WHERE status = 'PENDING';
\echo '=== OUTAGE: the provider was down for an hour, 200,000 more rows are pending and due'
INSERT INTO payment_outbox (payment_id, operation, status, attempts, next_attempt_at, created_at)
SELECT p.id, 'CHARGE', 'PENDING', 0, now() - (random() * interval '1 hour'), now()
FROM payment p WHERE p.status = 'SUCCEEDED' LIMIT 200000;
VACUUM (ANALYZE) payment_outbox;
\echo '=== Q7c outage: claimDue batch 20 with 200,000 due rows'
BEGIN;
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) UPDATE payment_outbox SET locked_until = now() + interval '30 seconds'
 WHERE id IN (SELECT id FROM payment_outbox WHERE status = 'PENDING' AND next_attempt_at <= now() AND (locked_until IS NULL OR locked_until <= now()) ORDER BY next_attempt_at LIMIT 20 FOR UPDATE SKIP LOCKED)
RETURNING id, payment_id, operation, attempts;
ROLLBACK;
\echo '=== Q9b outage: countPending with 202,300 pending (the gauge, once per metrics scrape)'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) SELECT count(*) FROM payment_outbox WHERE status = 'PENDING';
\echo '=== sizes'
SELECT relname, pg_size_pretty(pg_relation_size(oid)) AS size FROM pg_class
 WHERE relname IN ('payment','payment_pkey','payment_idempotency_key_uq','payment_external_reference_idx','payment_outbox','payment_outbox_pkey','payment_outbox_due_idx') ORDER BY relname;
\echo '=== foreign key payment_outbox.payment_id has an index?'
SELECT indexdef FROM pg_indexes WHERE tablename = 'payment_outbox';
\echo '=== is anything ever read by payment_id on the outbox? (pg_stat_user_tables seq scans since start)'
SELECT relname, seq_scan, idx_scan FROM pg_stat_user_tables WHERE relname IN ('payment','payment_outbox') ORDER BY 1;
