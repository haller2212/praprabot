package seraphim.dev.praprabot.region;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import seraphim.dev.praprabot.audit.AuditService;
import seraphim.dev.praprabot.common.exception.DomainException;
import seraphim.dev.praprabot.participant.ParticipantRepository;
import seraphim.dev.praprabot.user.User;

import java.time.Clock;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class RegionService {

    private final RegionRepository regions;
    private final ParticipantRepository participants;
    private final AuditService audit;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<Region> activeRegions() {
        return regions.findByActiveTrueOrderByNameAsc();
    }

    @Transactional(readOnly = true)
    public List<Region> allRegions() {
        return regions.findAllByOrderByNameAsc();
    }

    @Transactional(readOnly = true)
    public Optional<Region> findActive(long regionId) {
        return regions.findById(regionId).filter(Region::isActive);
    }

    @Transactional
    public Region create(String name, User actor) {
        String normalized = requireName(name);
        if (regions.findByNameIgnoreCase(normalized).isPresent()) {
            throw new DomainException("Регион уже существует.");
        }
        Region region = regions.save(new Region(normalized, clock.instant()));
        audit.log(actor.getId(), "REGION_CREATED", "REGION", region.getId(), normalized);
        return region;
    }

    @Transactional
    public Region rename(long regionId, String name, User actor) {
        String normalized = requireName(name);
        Region region = regions.findById(regionId)
                .orElseThrow(() -> new DomainException("Регион не найден."));
        regions.findByNameIgnoreCase(normalized)
                .filter(other -> !other.getId().equals(regionId))
                .ifPresent(other -> {
                    throw new DomainException("Регион с таким названием уже существует.");
                });
        String previous = region.getName();
        region.setName(normalized);
        Region saved = regions.save(region);
        audit.log(actor.getId(), "REGION_RENAMED", "REGION", regionId, previous + " -> " + normalized);
        return saved;
    }

    @Transactional
    public Region deactivate(long regionId, User actor) {
        Region region = regions.findById(regionId)
                .orElseThrow(() -> new DomainException("Регион не найден."));
        region.setActive(false);
        Region saved = regions.save(region);
        audit.log(actor.getId(), "REGION_DEACTIVATED", "REGION", regionId,
                region.getName() + ", participants=" + participants.countByRegionId(regionId));
        return saved;
    }

    private static String requireName(String name) {
        String normalized = name == null ? "" : name.trim();
        if (normalized.length() < 2 || normalized.length() > 128) {
            throw new DomainException("Название региона должно быть от 2 до 128 символов.");
        }
        return normalized;
    }
}
