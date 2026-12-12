package com.aulareserv.service;

import com.aulareserv.domain.Reservation;
import com.aulareserv.domain.Space;
import com.aulareserv.domain.enumeration.ReservationStatus;
import com.aulareserv.domain.enumeration.SpaceStatus;
import com.aulareserv.domain.enumeration.SpaceType;
import com.aulareserv.repository.ReservationRepository;
import com.aulareserv.repository.SpaceRepository;
import com.aulareserv.security.AuthoritiesConstants;
import com.aulareserv.security.SecurityUtils;
import com.aulareserv.service.dto.SpaceAvailabilityDTO;
import com.aulareserv.service.dto.SpaceAvailabilitySlotDTO;
import com.aulareserv.service.dto.SpaceDTO;
import com.aulareserv.service.error.DomainException;
import com.aulareserv.service.mapper.SpaceMapper;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service managing university {@link Space} entities and availability queries (RN-01 to RN-05, RF-05 to RF-09).
 */
@Service
@Transactional
public class SpaceService {

    private static final Logger LOG = LoggerFactory.getLogger(SpaceService.class);
    private static final String ENTITY_NAME = "space";
    private static final Set<ReservationStatus> ACTIVE_STATUSES = Set.of(ReservationStatus.CONFIRMED, ReservationStatus.PENDING);
    private static final Set<ReservationStatus> CONFIRMED_ONLY = Set.of(ReservationStatus.CONFIRMED);

    private final SpaceRepository spaceRepository;
    private final ReservationRepository reservationRepository;
    private final SpaceMapper spaceMapper;
    private final Clock clock;

    public SpaceService(
        SpaceRepository spaceRepository,
        ReservationRepository reservationRepository,
        SpaceMapper spaceMapper,
        Clock clock
    ) {
        this.spaceRepository = spaceRepository;
        this.reservationRepository = reservationRepository;
        this.spaceMapper = spaceMapper;
        this.clock = clock;
    }

    /**
     * Create a new space (RN-01, RN-02). Restricted to ROLE_ADMIN at the REST boundary.
     */
    public SpaceDTO create(SpaceDTO spaceDTO) {
        String normalizedCode = normalizeCode(spaceDTO.getCode());
        if (spaceRepository.existsByCodeIgnoreCase(normalizedCode)) {
            throw DomainException.conflict(ENTITY_NAME, "space.code.exists", "A space with code '" + normalizedCode + "' already exists");
        }
        validateSpaceAttributes(spaceDTO);

        Space space = spaceMapper.toEntity(spaceDTO);
        space.setId(null);
        space.setCode(normalizedCode);
        space.setName(spaceDTO.getName().trim());
        space.setLocation(spaceDTO.getLocation().trim());
        space.setDescription(spaceDTO.getDescription() != null ? spaceDTO.getDescription().trim() : null);
        if (space.getStatus() == null) {
            space.setStatus(SpaceStatus.AVAILABLE);
        }

        Space saved = spaceRepository.save(space);
        LOG.info("SPACE_CREATED spaceId={} code={} type={} status={}", saved.getId(), saved.getCode(), saved.getType(), saved.getStatus());
        return spaceMapper.toDto(saved);
    }

    /**
     * Update an existing space (RN-01, RN-02, RN-05). Restricted to ROLE_ADMIN.
     */
    public SpaceDTO update(Long id, SpaceDTO spaceDTO) {
        Space existing = spaceRepository
            .findById(id)
            .orElseThrow(() -> DomainException.notFound(ENTITY_NAME, "space.not.found", "Space not found with id " + id));

        String normalizedCode = normalizeCode(spaceDTO.getCode());
        if (spaceRepository.existsByCodeIgnoreCaseAndIdNot(normalizedCode, id)) {
            throw DomainException.conflict(ENTITY_NAME, "space.code.exists", "A space with code '" + normalizedCode + "' already exists");
        }
        validateSpaceAttributes(spaceDTO);

        SpaceStatus targetStatus = spaceDTO.getStatus() != null ? spaceDTO.getStatus() : existing.getStatus();
        if (targetStatus != SpaceStatus.AVAILABLE && existing.getStatus() != targetStatus) {
            assertNoActiveFutureReservations(existing.getId(), targetStatus);
        }

        existing.setCode(normalizedCode);
        existing.setName(spaceDTO.getName().trim());
        existing.setType(spaceDTO.getType());
        existing.setLocation(spaceDTO.getLocation().trim());
        existing.setCapacity(spaceDTO.getCapacity());
        existing.setStatus(targetStatus);
        existing.setDescription(spaceDTO.getDescription() != null ? spaceDTO.getDescription().trim() : null);
        existing.setProfessorOnly(Boolean.TRUE.equals(spaceDTO.getProfessorOnly()));
        existing.setRequiresApproval(Boolean.TRUE.equals(spaceDTO.getRequiresApproval()));

        Space saved = spaceRepository.save(existing);
        LOG.info("SPACE_UPDATED spaceId={} code={} status={}", saved.getId(), saved.getCode(), saved.getStatus());
        return spaceMapper.toDto(saved);
    }

    /**
     * Update only the operational status of a space (RN-05). Restricted to ROLE_ADMIN.
     */
    public SpaceDTO updateStatus(Long id, SpaceStatus newStatus) {
        if (newStatus == null) {
            throw DomainException.badRequest(ENTITY_NAME, "space.status.required", "Space status is required");
        }
        Space existing = spaceRepository
            .findById(id)
            .orElseThrow(() -> DomainException.notFound(ENTITY_NAME, "space.not.found", "Space not found with id " + id));

        if (newStatus != SpaceStatus.AVAILABLE && existing.getStatus() != newStatus) {
            assertNoActiveFutureReservations(existing.getId(), newStatus);
        }

        existing.setStatus(newStatus);
        Space saved = spaceRepository.save(existing);
        LOG.info("SPACE_STATUS_CHANGED spaceId={} code={} status={}", saved.getId(), saved.getCode(), saved.getStatus());
        return spaceMapper.toDto(saved);
    }

    /**
     * Physically delete a space only when it has no reservation history at all (RN-04).
     */
    public void delete(Long id) {
        Space existing = spaceRepository
            .findById(id)
            .orElseThrow(() -> DomainException.notFound(ENTITY_NAME, "space.not.found", "Space not found with id " + id));

        if (reservationRepository.existsBySpaceId(id)) {
            throw DomainException.conflict(
                ENTITY_NAME,
                "space.has.reservations",
                "Space '" + existing.getCode() + "' has reservation history and cannot be physically deleted; set it to INACTIVE instead"
            );
        }

        spaceRepository.delete(existing);
        LOG.info("SPACE_DELETED spaceId={} code={}", existing.getId(), existing.getCode());
    }

    /**
     * Get a single space respecting role visibility (RN-03: non-admins only view AVAILABLE spaces).
     */
    @Transactional(readOnly = true)
    public SpaceDTO findOne(Long id) {
        Space space = spaceRepository
            .findById(id)
            .orElseThrow(() -> DomainException.notFound(ENTITY_NAME, "space.not.found", "Space not found with id " + id));

        if (!isCurrentUserAdmin() && space.getStatus() != SpaceStatus.AVAILABLE) {
            throw DomainException.notFound(ENTITY_NAME, "space.not.found", "Space not available with id " + id);
        }
        return spaceMapper.toDto(space);
    }

    /**
     * Search spaces with optional filters and optional time-window availability filter (RF-08, RF-09, RN-03).
     */
    @Transactional(readOnly = true)
    public Page<SpaceDTO> findAll(
        SpaceType type,
        Integer minCapacity,
        String location,
        String search,
        SpaceStatus status,
        Instant availableFrom,
        Instant availableTo,
        Pageable pageable
    ) {
        if ((availableFrom != null && availableTo == null) || (availableFrom == null && availableTo != null)) {
            throw DomainException.badRequest(
                ENTITY_NAME,
                "space.availability.range.incomplete",
                "Both availableFrom and availableTo must be provided together"
            );
        }
        if (availableFrom != null && !availableFrom.isBefore(availableTo)) {
            throw DomainException.badRequest(
                ENTITY_NAME,
                "space.availability.range.invalid",
                "availableFrom must be strictly before availableTo"
            );
        }

        boolean isAdmin = isCurrentUserAdmin();
        SpaceStatus effectiveStatus = isAdmin ? status : SpaceStatus.AVAILABLE;

        Specification<Space> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (effectiveStatus != null) {
                predicates.add(cb.equal(root.get("status"), effectiveStatus));
            }
            if (type != null) {
                predicates.add(cb.equal(root.get("type"), type));
            }
            if (minCapacity != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("capacity"), minCapacity));
            }
            if (StringUtils.isNotBlank(location)) {
                predicates.add(cb.like(cb.lower(root.get("location")), "%" + location.trim().toLowerCase(Locale.ROOT) + "%"));
            }
            if (StringUtils.isNotBlank(search)) {
                String pattern = "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(cb.like(cb.lower(root.get("code")), pattern), cb.like(cb.lower(root.get("name")), pattern)));
            }
            if (availableFrom != null && availableTo != null) {
                Subquery<Long> subquery = query.subquery(Long.class);
                Root<Reservation> resRoot = subquery.from(Reservation.class);
                subquery.select(resRoot.get("id"));
                subquery.where(
                    cb.equal(resRoot.get("space"), root),
                    resRoot.get("status").in(CONFIRMED_ONLY),
                    cb.lessThan(resRoot.get("startTime"), availableTo),
                    cb.greaterThan(resRoot.get("endTime"), availableFrom)
                );
                predicates.add(cb.not(cb.exists(subquery)));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        return spaceRepository.findAll(spec, pageable).map(spaceMapper::toDto);
    }

    /**
     * Return occupied [startTime, endTime) intervals for a space without exposing any user PII (RF-09).
     */
    @Transactional(readOnly = true)
    public SpaceAvailabilityDTO getAvailability(Long spaceId, Instant from, Instant to) {
        if (from == null || to == null || !from.isBefore(to)) {
            throw DomainException.badRequest(
                ENTITY_NAME,
                "space.availability.range.invalid",
                "Parameters 'from' and 'to' are required and 'from' must be strictly before 'to'"
            );
        }

        Space space = spaceRepository
            .findById(spaceId)
            .orElseThrow(() -> DomainException.notFound(ENTITY_NAME, "space.not.found", "Space not found with id " + spaceId));

        if (!isCurrentUserAdmin() && space.getStatus() != SpaceStatus.AVAILABLE) {
            throw DomainException.notFound(ENTITY_NAME, "space.not.found", "Space not available with id " + spaceId);
        }

        List<SpaceAvailabilitySlotDTO> slots = reservationRepository
            .findOccupyingIntervalsForSpace(spaceId, CONFIRMED_ONLY, from, to)
            .stream()
            .map(r -> new SpaceAvailabilitySlotDTO(r.getStartTime(), r.getEndTime(), r.getStatus()))
            .toList();

        return new SpaceAvailabilityDTO(space.getId(), space.getCode(), space.getName(), from, to, slots);
    }

    private void assertNoActiveFutureReservations(Long spaceId, SpaceStatus targetStatus) {
        long activeFutureCount = reservationRepository.countActiveFutureBySpaceId(spaceId, ACTIVE_STATUSES, clock.instant());
        if (activeFutureCount > 0) {
            throw DomainException.conflict(
                ENTITY_NAME,
                "space.has.active.future.reservations",
                "Cannot change space status to " +
                targetStatus +
                " while " +
                activeFutureCount +
                " active future reservation(s) exist; resolve them first"
            );
        }
    }

    private String normalizeCode(String code) {
        if (StringUtils.isBlank(code)) {
            throw DomainException.badRequest(ENTITY_NAME, "space.code.required", "Space code is required");
        }
        return code.trim().toUpperCase(Locale.ROOT);
    }

    private void validateSpaceAttributes(SpaceDTO dto) {
        if (StringUtils.isBlank(dto.getName())) {
            throw DomainException.badRequest(ENTITY_NAME, "space.name.required", "Space name is required");
        }
        if (dto.getType() == null) {
            throw DomainException.badRequest(ENTITY_NAME, "space.type.required", "Space type is required");
        }
        if (StringUtils.isBlank(dto.getLocation())) {
            throw DomainException.badRequest(ENTITY_NAME, "space.location.required", "Space location is required");
        }
        if (dto.getCapacity() == null || dto.getCapacity() < 1) {
            throw DomainException.badRequest(ENTITY_NAME, "space.capacity.invalid", "Space capacity must be at least 1");
        }
    }

    private boolean isCurrentUserAdmin() {
        return SecurityUtils.hasCurrentUserThisAuthority(AuthoritiesConstants.ADMIN);
    }
}
