package seraphim.dev.praprabot.notification;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface OutboxRepository extends JpaRepository<OutboxMessage, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from OutboxMessage m where m.dedupKey = :dedupKey")
    Optional<OutboxMessage> findByDedupKeyForUpdate(@Param("dedupKey") String dedupKey);

    @Transactional
    @Query(value = """
            WITH candidates AS (
                SELECT id
                FROM outbox_messages
                WHERE (status = 'PENDING' AND next_attempt_at <= :now)
                   OR (status = 'PROCESSING' AND lease_until <= :now)
                ORDER BY id
                FOR UPDATE SKIP LOCKED
                LIMIT :batchSize
            )
            UPDATE outbox_messages AS message
            SET status = 'PROCESSING',
                claim_token = :claimToken,
                lease_until = :leaseUntil
            FROM candidates
            WHERE message.id = candidates.id
            RETURNING message.id
            """, nativeQuery = true)
    List<Long> claimDue(@Param("now") Instant now,
                        @Param("leaseUntil") Instant leaseUntil,
                        @Param("claimToken") String claimToken,
                        @Param("batchSize") int batchSize);

    List<OutboxMessage> findAllByClaimTokenOrderById(String claimToken);

    @Modifying
    @Transactional
    @Query(value = """
            UPDATE outbox_messages
            SET status = 'SENT', sent_at = :now, last_error = NULL,
                next_attempt_at = :now, claim_token = NULL, lease_until = NULL
            WHERE id = :id AND status = 'PROCESSING' AND claim_token = :claimToken
            """, nativeQuery = true)
    int markSentIfClaimed(@Param("id") long id, @Param("claimToken") String claimToken,
                          @Param("now") Instant now);

    @Modifying
    @Transactional
    @Query(value = """
            UPDATE outbox_messages
            SET attempts = attempts + 1,
                last_error = :error,
                next_attempt_at = :nextAttemptAt,
                status = CASE WHEN attempts + 1 >= :maxAttempts THEN 'FAILED' ELSE 'PENDING' END,
                claim_token = NULL, lease_until = NULL
            WHERE id = :id AND status = 'PROCESSING' AND claim_token = :claimToken
            """, nativeQuery = true)
    int markFailedIfClaimed(@Param("id") long id, @Param("claimToken") String claimToken,
                            @Param("error") String error, @Param("nextAttemptAt") Instant nextAttemptAt,
                            @Param("maxAttempts") int maxAttempts);
}
