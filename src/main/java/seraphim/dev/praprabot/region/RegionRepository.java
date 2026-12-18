package seraphim.dev.praprabot.region;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface RegionRepository extends JpaRepository<Region, Long> {

    Optional<Region> findByNameIgnoreCase(String name);

    List<Region> findByActiveTrueOrderByNameAsc();

    List<Region> findAllByOrderByNameAsc();
}
