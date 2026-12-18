package seraphim.dev.praprabot.region;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class RegionService {

    private final RegionRepository regions;

    @Transactional(readOnly = true)
    public List<Region> activeRegions() {
        return regions.findByActiveTrueOrderByNameAsc();
    }

    @Transactional(readOnly = true)
    public Optional<Region> findActive(long regionId) {
        return regions.findById(regionId).filter(Region::isActive);
    }
}
