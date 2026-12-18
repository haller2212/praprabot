package seraphim.dev.praprabot.report;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ReportRepository extends JpaRepository<Report, Long> {

    List<Report> findByStatusOrderByCreatedAtAsc(ReportStatus status);

    List<Report> findByTypeOrderByCreatedAtDesc(ReportType type);

    List<Report> findByAuthorUserIdOrderByCreatedAtDesc(Long authorUserId);
}
