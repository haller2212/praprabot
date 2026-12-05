package seraphim.dev.praprabot.telegram;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ProcessedUpdateRepository extends JpaRepository<ProcessedUpdate, Long> {

    boolean existsByUpdateId(Long updateId);
}
