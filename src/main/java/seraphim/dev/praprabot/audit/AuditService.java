package seraphim.dev.praprabot.audit;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;

@Service
@RequiredArgsConstructor
public class AuditService {

    private static final int MAX_DETAILS = 4000;

    private final AuditLogRepository logs;
    private final Clock clock;

    @Transactional
    public void log(Long actorUserId, String action, String entityType, Long entityId, String details) {
        String normalized = details;
        if (normalized != null && normalized.length() > MAX_DETAILS) {
            normalized = normalized.substring(0, MAX_DETAILS);
        }
        logs.save(new AuditLog(actorUserId, action, entityType, entityId, normalized, clock.instant()));
    }

    @Transactional(readOnly = true)
    public List<AuditLog> latest(int limit) {
        return logs.findTop50ByOrderByCreatedAtDesc().stream().limit(limit).toList();
    }
}
