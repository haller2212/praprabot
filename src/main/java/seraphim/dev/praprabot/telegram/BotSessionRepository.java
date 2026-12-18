package seraphim.dev.praprabot.telegram;

import org.springframework.data.jpa.repository.JpaRepository;

public interface BotSessionRepository extends JpaRepository<BotSession, Long> {

    void deleteByUserId(Long userId);
}
