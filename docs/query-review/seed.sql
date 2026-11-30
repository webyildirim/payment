-- Seed for the query review (docs/query-review.md): about 1 million payments and 1 million outbox rows.
\set ON_ERROR_STOP on
\timing on
-- 1,000,000 payments over the last 90 days. 2,300 are still PENDING (the live backlog), the rest are settled.
INSERT INTO payment (id, amount, currency, payment_method_token, status, created_at, updated_at, version,
                     idempotency_key, request_fingerprint, external_reference)
SELECT gen_random_uuid(),
       round((random()*500+1)::numeric, 2), 'EUR', 'tok_visa',
       CASE WHEN n <= 2300 THEN 'PENDING'
            WHEN n % 20 = 0 THEN 'DECLINED'
            WHEN n % 25 = 0 THEN 'REFUNDED'
            ELSE 'SUCCEEDED' END,
       now() - (random() * interval '90 days'), now(), 0,
       'key-' || n || '-' || md5(n::text), md5(n::text),
       CASE WHEN n % 10 < 3 THEN 'ORD-' || (n % 300000) ELSE NULL END   -- 30% carry a reference, about 3 attempts per order
FROM generate_series(1, 1000000) AS n;
-- One very busy merchant order reference: 20,000 payments, to see what a deep page costs.
INSERT INTO payment (id, amount, currency, payment_method_token, status, created_at, updated_at, version,
                     idempotency_key, request_fingerprint, external_reference)
SELECT gen_random_uuid(), 10, 'EUR', 'tok_visa', 'SUCCEEDED',
       now() - (random() * interval '30 days'), now(), 0, 'hot-' || n, md5('hot' || n), 'HOT-1'
FROM generate_series(1, 20000) AS n;
-- Outbox: one CHARGE per payment. Settled ones are DONE, the 2,300 backlog is PENDING (2,000 due now, 300 retrying later),
-- plus 40 DEAD rows.
INSERT INTO payment_outbox (payment_id, operation, status, attempts, next_attempt_at, created_at, finished_at)
SELECT p.id, 'CHARGE', 'DONE', 1, p.created_at, p.created_at, p.created_at + interval '2 seconds'
FROM payment p WHERE p.status <> 'PENDING';
INSERT INTO payment_outbox (payment_id, operation, status, attempts, next_attempt_at, created_at)
SELECT id, 'CHARGE', 'PENDING', CASE WHEN rn <= 2000 THEN 0 ELSE 3 END,
       CASE WHEN rn <= 2000 THEN now() - interval '1 second' ELSE now() + interval '2 minutes' END, now()
FROM (SELECT id, row_number() OVER () rn FROM payment WHERE status = 'PENDING') s;
UPDATE payment_outbox SET status = 'DEAD', attempts = 10, last_error = 'timeout', finished_at = now()
 WHERE id IN (SELECT id FROM payment_outbox WHERE status = 'DONE' ORDER BY id LIMIT 40);
VACUUM (ANALYZE) payment;
VACUUM (ANALYZE) payment_outbox;
SELECT 'payment' t, count(*) FROM payment UNION ALL SELECT 'outbox', count(*) FROM payment_outbox;
SELECT status, count(*) FROM payment_outbox GROUP BY 1 ORDER BY 1;
SELECT pg_size_pretty(pg_total_relation_size('payment')) payment_size, pg_size_pretty(pg_total_relation_size('payment_outbox')) outbox_size;
