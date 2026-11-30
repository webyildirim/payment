package com.webyildirim.payment.adapter.out.persistence;

import com.webyildirim.payment.application.Operation;
import com.webyildirim.payment.application.port.OutboxRepository;
import com.webyildirim.payment.domain.PaymentId;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Plain SQL on purpose: the claim query is the heart of the outbox and it should be readable as SQL. */
@ApplicationScoped
class PostgresOutboxRepository implements OutboxRepository {

    private final EntityManager em;

    PostgresOutboxRepository(EntityManager em) {
        this.em = em;
    }

    @Override
    public void enqueue(PaymentId paymentId, Operation operation, Instant now) {
        em.createNativeQuery("""
                        INSERT INTO payment_outbox (payment_id, operation, next_attempt_at, created_at)
                        VALUES (:paymentId, :operation, :now, :now)
                        """)
                .setParameter("paymentId", paymentId.value())
                .setParameter("operation", operation.name())
                .setParameter("now", now)
                .executeUpdate();
    }

    /**
     * FOR UPDATE SKIP LOCKED lets several pollers run at once: each one locks the rows it picked and the
     * others step over them instead of waiting. The lease (locked_until) outlives the transaction, so a
     * task stays ours while we call the provider with no transaction open.
     */
    @Override
    @SuppressWarnings("unchecked")
    public List<Task> claimDue(Instant now, int limit, Duration lease) {
        List<Object[]> rows = em.createNativeQuery("""
                        UPDATE payment_outbox
                           SET locked_until = :leaseEnd
                         WHERE id IN (SELECT id
                                        FROM payment_outbox
                                       WHERE status = 'PENDING'
                                         AND next_attempt_at <= :now
                                         AND (locked_until IS NULL OR locked_until <= :now)
                                       ORDER BY next_attempt_at
                                       LIMIT :limit
                                         FOR UPDATE SKIP LOCKED)
                        RETURNING id, payment_id, operation, attempts
                        """)
                .setParameter("now", now)
                .setParameter("leaseEnd", now.plus(lease))
                .setParameter("limit", limit)
                .getResultList();
        return rows.stream()
                .map(r -> new Task(
                        ((Number) r[0]).longValue(),
                        new PaymentId((UUID) r[1]),
                        Operation.valueOf((String) r[2]),
                        ((Number) r[3]).intValue()))
                .toList();
    }

    @Override
    public void markDone(long taskId, Instant now) {
        em.createNativeQuery("""
                        UPDATE payment_outbox SET status = 'DONE', finished_at = :now, locked_until = NULL WHERE id = :id
                        """)
                .setParameter("id", taskId)
                .setParameter("now", now)
                .executeUpdate();
    }

    @Override
    public void scheduleRetry(long taskId, int attempts, Instant nextAttemptAt, String error) {
        em.createNativeQuery("""
                        UPDATE payment_outbox
                           SET attempts = :attempts, next_attempt_at = :next, last_error = :error, locked_until = NULL
                         WHERE id = :id
                        """)
                .setParameter("id", taskId)
                .setParameter("attempts", attempts)
                .setParameter("next", nextAttemptAt)
                .setParameter("error", error)
                .executeUpdate();
    }

    @Override
    public void markDead(long taskId, int attempts, String error, Instant now) {
        em.createNativeQuery("""
                        UPDATE payment_outbox
                           SET status = 'DEAD', attempts = :attempts, last_error = :error, finished_at = :now, locked_until = NULL
                         WHERE id = :id
                        """)
                .setParameter("id", taskId)
                .setParameter("attempts", attempts)
                .setParameter("error", error)
                .setParameter("now", now)
                .executeUpdate();
    }

    /** SKIP LOCKED for the same reason as the claim: a second replica cleaning at the same moment steps over these rows. */
    @Override
    public int deleteFinishedBefore(Instant cutoff, int limit) {
        return em.createNativeQuery("""
                        DELETE FROM payment_outbox
                         WHERE id IN (SELECT id
                                        FROM payment_outbox
                                       WHERE status = 'DONE'
                                         AND finished_at < :cutoff
                                       ORDER BY finished_at
                                       LIMIT :limit
                                         FOR UPDATE SKIP LOCKED)
                        """)
                .setParameter("cutoff", cutoff)
                .setParameter("limit", limit)
                .executeUpdate();
    }

    @Override
    public long countPending() {
        return ((Number) em.createNativeQuery("SELECT count(*) FROM payment_outbox WHERE status = 'PENDING'")
                .getSingleResult()).longValue();
    }
}
