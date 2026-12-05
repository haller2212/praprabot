package seraphim.dev.praprabot.notification;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface OutboxRepository extends JpaRepository<OutboxMessage, Long> {

    @Query("""
            select m from OutboxMessage m
            where m.status = :status and m.nextAttemptAt <= :now
            order by m.id
            """)
    List<OutboxMessage> findReady(
            @Param("status") OutboxStatus status,
            @Param("now") Instant now,
            Pageable pageable);

    boolean existsByDedupKey(String dedupKey);
}
