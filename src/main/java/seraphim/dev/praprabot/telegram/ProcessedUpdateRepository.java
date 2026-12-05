package seraphim.dev.praprabot.telegram;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface ProcessedUpdateRepository extends JpaRepository<ProcessedUpdate, Long> {

    boolean existsByUpdateId(Long updateId);

    @Query("select max(p.updateId) from ProcessedUpdate p")
    Optional<Long> findMaxUpdateId();
}
