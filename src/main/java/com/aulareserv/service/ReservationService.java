package com.aulareserv.service;

import com.aulareserv.config.ApplicationProperties;
import com.aulareserv.domain.Authority;
import com.aulareserv.domain.Reservation;
import com.aulareserv.domain.Space;
import com.aulareserv.domain.User;
import com.aulareserv.domain.enumeration.ReservationStatus;
import com.aulareserv.domain.enumeration.SpaceStatus;
import com.aulareserv.repository.ReservationRepository;
import com.aulareserv.repository.SpaceRepository;
import com.aulareserv.repository.UserRepository;
import com.aulareserv.security.AuthoritiesConstants;
import com.aulareserv.security.SecurityUtils;
import com.aulareserv.service.dto.CreateReservationRequestDTO;
import com.aulareserv.service.dto.ReservationDTO;
import com.aulareserv.service.dto.SpaceAvailabilityDTO;
import com.aulareserv.service.dto.SpaceAvailabilitySlotDTO;
import com.aulareserv.service.error.DomainException;
import com.aulareserv.service.logging.AuditEventLogger;
import com.aulareserv.service.mapper.ReservationMapper;
import jakarta.persistence.criteria.Predicate;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Core reservation engine implementing AulaReserv lifecycle and business rules:
 * - Creation always starts in PENDING with owner derived strictly from SecurityContextHolder.
 * - Availability uses semi-open intervals [startTime, endTime) so consecutive slots are valid.
 * - Approval acquires a row-level pessimistic write lock (SELECT ... FOR UPDATE) on Space,
 *   re-verifies all business conditions inside the transaction, and relies on PostgreSQL's
 *   EXCLUDE USING gist constraint over CONFIRMED reservations as defense in depth.
 */
@Service
@Transactional
public class ReservationService {

    private static final String ENTITY_NAME = "reservation";
    private static final int MIN_ADMIN_REASON_LENGTH = 10;
    private static final String POSTGRES_EXCLUSION_VIOLATION_STATE = "23P01";
    private static final Set<ReservationStatus> ACTIVE_STATUSES = Set.of(ReservationStatus.CONFIRMED, ReservationStatus.PENDING);
    private static final Set<ReservationStatus> CONFIRMED_ONLY = Set.of(ReservationStatus.CONFIRMED);

    private final ReservationRepository reservationRepository;
    private final SpaceRepository spaceRepository;
    private final UserRepository userRepository;
    private final ReservationMapper reservationMapper;
    private final ApplicationProperties applicationProperties;
    private final Clock clock;
    private final AuditEventLogger auditEventLogger;

    public ReservationService(
        ReservationRepository reservationRepository,
        SpaceRepository spaceRepository,
        UserRepository userRepository,
        ReservationMapper reservationMapper,
        ApplicationProperties applicationProperties,
        Clock clock,
        AuditEventLogger auditEventLogger
    ) {
        this.reservationRepository = reservationRepository;
        this.spaceRepository = spaceRepository;
        this.userRepository = userRepository;
        this.reservationMapper = reservationMapper;
        this.applicationProperties = applicationProperties;
        this.clock = clock;
        this.auditEventLogger = auditEventLogger;
    }

    /**
     * Create a new reservation request. Always sets initial status to PENDING and derives
     * the owner from the authenticated SecurityContext (never from client payload).
     */
    public ReservationDTO create(CreateReservationRequestDTO request) {
        Instant now = clock.instant();
        User currentUser = getCurrentActiveUser();
        Set<String> roles = extractRoles(currentUser);
        boolean isAdmin = roles.contains(AuthoritiesConstants.ADMIN);
        boolean isTeacher = roles.contains(AuthoritiesConstants.TEACHER);

        validatePurpose(request.getPurpose(), request.getSpaceId(), currentUser.getLogin());
        validateTemporalRules(
            request.getStartTime(),
            request.getEndTime(),
            now,
            isAdmin,
            isTeacher,
            request.getSpaceId(),
            currentUser.getLogin()
        );

        Space space = spaceRepository
            .findById(request.getSpaceId())
            .orElseThrow(() -> DomainException.notFound(ENTITY_NAME, "space.not.found", "Space not found with id " + request.getSpaceId()));

        // RN-03: Space must be AVAILABLE
        if (space.getStatus() != SpaceStatus.AVAILABLE) {
            auditEventLogger.reservationConflict(
                null,
                space.getId(),
                currentUser.getLogin(),
                "space.unavailable",
                "Space is not available for reservations"
            );
            throw DomainException.conflict(
                ENTITY_NAME,
                "space.unavailable",
                "Space '" + space.getCode() + "' is currently " + space.getStatus() + " and cannot be reserved"
            );
        }

        // RN-13: Role access to professor_only spaces
        if (Boolean.TRUE.equals(space.getProfessorOnly()) && !isAdmin && !isTeacher) {
            auditEventLogger.accessDenied(currentUser.getLogin(), "POST", "/api/reservations", null, space.getId(), "space.professor.only");
            throw DomainException.forbidden(
                ENTITY_NAME,
                "space.professor.only",
                "Space '" + space.getCode() + "' is restricted to teachers and administrators"
            );
        }

        // RN-14: Configurable active future reservation quota & no self-overlap against confirmed slots
        if (!isAdmin) {
            int maxActive = isTeacher
                ? applicationProperties.getReservation().getProfessorMaxActiveReservations()
                : applicationProperties.getReservation().getStudentMaxActiveReservations();
            long currentActive = reservationRepository.countActiveFutureByUserId(currentUser.getId(), ACTIVE_STATUSES, now);
            if (currentActive >= maxActive) {
                auditEventLogger.reservationConflict(
                    null,
                    space.getId(),
                    currentUser.getLogin(),
                    "reservation.limit.exceeded",
                    "Maximum active future reservations limit reached"
                );
                throw DomainException.conflict(
                    ENTITY_NAME,
                    "reservation.limit.exceeded",
                    "Maximum active future reservations limit (" + maxActive + ") reached"
                );
            }

            if (
                reservationRepository.existsOverlappingForUser(
                    currentUser.getId(),
                    CONFIRMED_ONLY,
                    request.getStartTime(),
                    request.getEndTime()
                )
            ) {
                auditEventLogger.reservationConflict(
                    null,
                    space.getId(),
                    currentUser.getLogin(),
                    "reservation.user.overlap",
                    "User already has a confirmed overlapping reservation"
                );
                throw DomainException.conflict(
                    ENTITY_NAME,
                    "reservation.user.overlap",
                    "User already has a confirmed reservation overlapping this time range"
                );
            }
        }

        // RN-09: Reject immediately if an already CONFIRMED reservation overlaps [startTime, endTime)
        if (!isSpaceAvailable(space.getId(), request.getStartTime(), request.getEndTime())) {
            auditEventLogger.reservationConflict(
                null,
                space.getId(),
                currentUser.getLogin(),
                "reservation.overlap",
                "Reservation time conflict"
            );
            throw DomainException.conflict(
                ENTITY_NAME,
                "reservation.overlap",
                "Space '" + space.getCode() + "' already has a confirmed reservation during the requested time range"
            );
        }

        Reservation reservation = new Reservation();
        reservation.setSpace(space);
        reservation.setUser(currentUser); // RN-17: strictly from SecurityContext
        reservation.setStartTime(request.getStartTime());
        reservation.setEndTime(request.getEndTime());
        reservation.setStatus(ReservationStatus.PENDING); // Creation always starts as PENDING
        reservation.setPurpose(request.getPurpose().trim());

        Reservation saved = reservationRepository.saveAndFlush(reservation);
        auditEventLogger.reservationCreated(saved.getId(), space.getId(), currentUser.getLogin(), saved.getStatus().name());
        return reservationMapper.toDto(saved, now);
    }

    /**
     * Validate space availability over semi-open interval [startTime, endTime) against CONFIRMED reservations.
     * Consecutive intervals (e.g., [10:00, 11:00) and [11:00, 12:00)) are valid and do not overlap.
     */
    @Transactional(readOnly = true)
    public boolean isSpaceAvailable(Long spaceId, Instant startTime, Instant endTime) {
        if (spaceId == null || startTime == null || endTime == null || !startTime.isBefore(endTime)) {
            throw DomainException.badRequest(
                ENTITY_NAME,
                "reservation.availability.range.invalid",
                "Valid spaceId and time range (startTime < endTime) are required"
            );
        }
        return !reservationRepository.existsOverlappingForSpace(spaceId, CONFIRMED_ONLY, startTime, endTime);
    }

    /**
     * Return PII-free confirmed occupied intervals for a space within [from, to).
     */
    @Transactional(readOnly = true)
    public SpaceAvailabilityDTO getSpaceAvailability(Long spaceId, Instant from, Instant to) {
        if (from == null || to == null || !from.isBefore(to)) {
            throw DomainException.badRequest(
                ENTITY_NAME,
                "reservation.availability.range.invalid",
                "Parameters 'from' and 'to' are required and 'from' must be strictly before 'to'"
            );
        }

        Space space = spaceRepository
            .findById(spaceId)
            .orElseThrow(() -> DomainException.notFound(ENTITY_NAME, "space.not.found", "Space not found with id " + spaceId));

        boolean isAdmin = SecurityUtils.hasCurrentUserThisAuthority(AuthoritiesConstants.ADMIN);
        if (!isAdmin && space.getStatus() != SpaceStatus.AVAILABLE) {
            throw DomainException.notFound(ENTITY_NAME, "space.not.found", "Space not available with id " + spaceId);
        }

        List<SpaceAvailabilitySlotDTO> slots = reservationRepository
            .findOccupyingIntervalsForSpace(spaceId, CONFIRMED_ONLY, from, to)
            .stream()
            .map(r -> new SpaceAvailabilitySlotDTO(r.getStartTime(), r.getEndTime(), r.getStatus()))
            .toList();

        return new SpaceAvailabilityDTO(space.getId(), space.getCode(), space.getName(), from, to, slots);
    }

    /**
     * Get a single reservation verifying ownership for non-admin users (RN-15, Anti-IDOR).
     */
    @Transactional(readOnly = true)
    public ReservationDTO findOne(Long id) {
        Instant now = clock.instant();
        User currentUser = getCurrentActiveUser();
        boolean isAdmin = extractRoles(currentUser).contains(AuthoritiesConstants.ADMIN);

        Reservation reservation = reservationRepository
            .findWithDetailsById(id)
            .orElseThrow(() -> DomainException.notFound(ENTITY_NAME, "reservation.not.found", "Reservation not found with id " + id));

        if (!isAdmin && !reservation.getUser().getId().equals(currentUser.getId())) {
            auditEventLogger.accessDenied(
                currentUser.getLogin(),
                "GET",
                "/api/reservations/" + id,
                id,
                reservation.getSpace().getId(),
                "reservation.forbidden"
            );
            throw DomainException.forbidden(ENTITY_NAME, "reservation.forbidden", "You are not allowed to access this reservation");
        }

        return reservationMapper.toDto(reservation, now);
    }

    /**
     * List current user's own reservations (RF-12).
     */
    @Transactional(readOnly = true)
    public Page<ReservationDTO> findMyReservations(ReservationStatus status, Instant from, Instant to, Pageable pageable) {
        Instant now = clock.instant();
        User currentUser = getCurrentActiveUser();
        return findFiltered(currentUser.getId(), null, status, from, to, pageable, now);
    }

    /**
     * Global administrative listing of all reservations with filters (RF-13). Restricted to ROLE_ADMIN.
     */
    @Transactional(readOnly = true)
    public Page<ReservationDTO> findAllAdmin(
        Long spaceId,
        Long userId,
        ReservationStatus status,
        Instant from,
        Instant to,
        Pageable pageable
    ) {
        Instant now = clock.instant();
        return findFiltered(userId, spaceId, status, from, to, pageable, now);
    }

    /**
     * Approve a PENDING reservation inside a transaction protected by a row-level pessimistic write lock
     * on the target Space (SELECT ... FOR UPDATE), re-verifying all relevant business conditions to
     * prevent concurrent approval of overlapping reservations (ADR-04).
     */
    public ReservationDTO approve(Long id) {
        Instant now = clock.instant();
        User admin = getCurrentActiveUser();

        // Step 1: resolve spaceId without loading Reservation into Hibernate L1 cache yet
        Long spaceId = reservationRepository
            .findSpaceIdById(id)
            .orElseThrow(() -> DomainException.notFound(ENTITY_NAME, "reservation.not.found", "Reservation not found with id " + id));

        // Step 2 (ADR-04 Layer 1): acquire pessimistic write lock on Space row to serialize approvals on this Space
        Space lockedSpace = spaceRepository
            .findByIdForUpdate(spaceId)
            .orElseThrow(() -> DomainException.notFound(ENTITY_NAME, "space.not.found", "Space not found with id " + spaceId));

        // Step 3: load fresh Reservation state AFTER acquiring the lock
        Reservation reservation = reservationRepository
            .findWithDetailsById(id)
            .orElseThrow(() -> DomainException.notFound(ENTITY_NAME, "reservation.not.found", "Reservation not found with id " + id));

        // Step 4: re-verify ALL relevant conditions inside the locked transaction
        if (reservation.getStatus() != ReservationStatus.PENDING) {
            auditEventLogger.reservationConflict(
                reservation.getId(),
                lockedSpace.getId(),
                admin.getLogin(),
                "reservation.not.pending",
                "Only PENDING reservations can be approved"
            );
            throw DomainException.conflict(
                ENTITY_NAME,
                "reservation.not.pending",
                "Only PENDING reservations can be approved (current status: " + reservation.getStatus() + ")"
            );
        }
        if (lockedSpace.getStatus() != SpaceStatus.AVAILABLE) {
            auditEventLogger.reservationConflict(
                reservation.getId(),
                lockedSpace.getId(),
                admin.getLogin(),
                "space.unavailable",
                "Space is unavailable for approval"
            );
            throw DomainException.conflict(
                ENTITY_NAME,
                "space.unavailable",
                "Space '" + lockedSpace.getCode() + "' is currently " + lockedSpace.getStatus() + " and cannot approve reservations"
            );
        }
        if (!reservation.getUser().isActivated()) {
            auditEventLogger.reservationConflict(
                reservation.getId(),
                lockedSpace.getId(),
                admin.getLogin(),
                "user.inactive",
                "Reservation owner is inactive"
            );
            throw DomainException.conflict(
                ENTITY_NAME,
                "user.inactive",
                "Reservation owner '" + reservation.getUser().getLogin() + "' is no longer active"
            );
        }
        if (!now.isBefore(reservation.getStartTime())) {
            auditEventLogger.reservationConflict(
                reservation.getId(),
                lockedSpace.getId(),
                admin.getLogin(),
                "reservation.already.started",
                "Cannot approve a reservation whose start time has already passed"
            );
            throw DomainException.conflict(
                ENTITY_NAME,
                "reservation.already.started",
                "Cannot approve a reservation whose start time has already passed"
            );
        }
        validateCoreTimeBounds(reservation.getStartTime(), reservation.getEndTime(), lockedSpace.getId(), admin.getLogin());

        // Re-check semi-open interval [startTime, endTime) exclusivity against CONFIRMED reservations
        if (!isSpaceAvailable(lockedSpace.getId(), reservation.getStartTime(), reservation.getEndTime())) {
            auditEventLogger.reservationConflict(
                reservation.getId(),
                lockedSpace.getId(),
                admin.getLogin(),
                "reservation.overlap",
                "Reservation time conflict"
            );
            throw DomainException.conflict(
                ENTITY_NAME,
                "reservation.overlap",
                "Space '" + lockedSpace.getCode() + "' already has a confirmed overlapping reservation"
            );
        }

        // Re-check user has no overlapping CONFIRMED reservation on another space (RN-14)
        boolean ownerIsAdmin = extractRoles(reservation.getUser()).contains(AuthoritiesConstants.ADMIN);
        if (
            !ownerIsAdmin &&
            reservationRepository.existsOverlappingForUser(
                reservation.getUser().getId(),
                CONFIRMED_ONLY,
                reservation.getStartTime(),
                reservation.getEndTime()
            )
        ) {
            auditEventLogger.reservationConflict(
                reservation.getId(),
                lockedSpace.getId(),
                admin.getLogin(),
                "reservation.user.overlap",
                "User already has a confirmed overlapping reservation in another space"
            );
            throw DomainException.conflict(
                ENTITY_NAME,
                "reservation.user.overlap",
                "User already has a confirmed overlapping reservation in another space"
            );
        }

        reservation.setStatus(ReservationStatus.CONFIRMED);
        reservation.setReviewedBy(admin.getLogin());
        reservation.setReviewedAt(now);

        try {
            // Step 5 (ADR-04 Layer 2): flush within TX so PostgreSQL EXCLUDE USING gist (23P01) is enforced immediately
            Reservation saved = reservationRepository.saveAndFlush(reservation);
            auditEventLogger.reservationApproved(saved.getId(), lockedSpace.getId(), saved.getUser().getLogin(), admin.getLogin());
            return reservationMapper.toDto(saved, now);
        } catch (DataIntegrityViolationException ex) {
            if (isExclusionViolation(ex)) {
                auditEventLogger.reservationConflict(
                    reservation.getId(),
                    lockedSpace.getId(),
                    admin.getLogin(),
                    "reservation.overlap",
                    "Reservation time conflict enforced by database constraint"
                );
                throw DomainException.conflict(
                    ENTITY_NAME,
                    "reservation.overlap",
                    "Space '" + lockedSpace.getCode() + "' already has a confirmed overlapping reservation"
                );
            }
            throw ex;
        }
    }

    /**
     * Reject a PENDING reservation with mandatory reviewReason (ADR-02, RN-21). Restricted to ROLE_ADMIN.
     */
    public ReservationDTO reject(Long id, String reviewReason) {
        Instant now = clock.instant();
        User admin = getCurrentActiveUser();

        if (StringUtils.isBlank(reviewReason) || reviewReason.trim().length() < MIN_ADMIN_REASON_LENGTH) {
            auditEventLogger.invalidReservation(
                null,
                admin.getLogin(),
                "reservation.review.reason.required",
                "Rejection requires a reason of at least " + MIN_ADMIN_REASON_LENGTH + " characters"
            );
            throw DomainException.badRequest(
                ENTITY_NAME,
                "reservation.review.reason.required",
                "Rejection requires a reason of at least " + MIN_ADMIN_REASON_LENGTH + " characters"
            );
        }

        Reservation reservation = reservationRepository
            .findWithDetailsById(id)
            .orElseThrow(() -> DomainException.notFound(ENTITY_NAME, "reservation.not.found", "Reservation not found with id " + id));

        if (reservation.getStatus() != ReservationStatus.PENDING) {
            auditEventLogger.reservationConflict(
                reservation.getId(),
                reservation.getSpace().getId(),
                admin.getLogin(),
                "reservation.not.pending",
                "Only PENDING reservations can be rejected"
            );
            throw DomainException.conflict(
                ENTITY_NAME,
                "reservation.not.pending",
                "Only PENDING reservations can be rejected (current status: " + reservation.getStatus() + ")"
            );
        }
        if (!now.isBefore(reservation.getStartTime())) {
            auditEventLogger.reservationConflict(
                reservation.getId(),
                reservation.getSpace().getId(),
                admin.getLogin(),
                "reservation.already.started",
                "Cannot reject a reservation whose start time has already passed"
            );
            throw DomainException.conflict(
                ENTITY_NAME,
                "reservation.already.started",
                "Cannot reject a reservation whose start time has already passed"
            );
        }

        reservation.setStatus(ReservationStatus.REJECTED);
        reservation.setReviewedBy(admin.getLogin());
        reservation.setReviewedAt(now);
        reservation.setReviewReason(reviewReason.trim());

        Reservation saved = reservationRepository.save(reservation);
        auditEventLogger.reservationRejected(saved.getId(), saved.getSpace().getId(), saved.getUser().getLogin(), admin.getLogin());
        return reservationMapper.toDto(saved, now);
    }

    /**
     * Cancel a reservation (RN-15 own cancellation without minimum advance cutoff; RN-16 admin cancellation with mandatory reason).
     */
    public ReservationDTO cancel(Long id, String reason) {
        Instant now = clock.instant();
        User currentUser = getCurrentActiveUser();
        boolean isAdmin = extractRoles(currentUser).contains(AuthoritiesConstants.ADMIN);

        Reservation reservation = reservationRepository
            .findWithDetailsById(id)
            .orElseThrow(() -> DomainException.notFound(ENTITY_NAME, "reservation.not.found", "Reservation not found with id " + id));

        boolean isOwner = reservation.getUser().getId().equals(currentUser.getId());
        if (!isAdmin && !isOwner) {
            auditEventLogger.accessDenied(
                currentUser.getLogin(),
                "POST",
                "/api/reservations/" + id + "/cancel",
                id,
                reservation.getSpace().getId(),
                "reservation.forbidden"
            );
            throw DomainException.forbidden(ENTITY_NAME, "reservation.forbidden", "You are not allowed to cancel this reservation");
        }

        // RN-19: Terminal states cannot be modified
        ReservationStatus effectiveStatus = reservationMapper.resolveEffectiveStatus(reservation, now);
        if (!ACTIVE_STATUSES.contains(effectiveStatus)) {
            auditEventLogger.reservationConflict(
                reservation.getId(),
                reservation.getSpace().getId(),
                currentUser.getLogin(),
                "reservation.not.cancellable",
                "Reservation in terminal status cannot be cancelled"
            );
            throw DomainException.conflict(
                ENTITY_NAME,
                "reservation.not.cancellable",
                "Reservation in status " + effectiveStatus + " cannot be cancelled"
            );
        }

        // RN-15: Own cancellation allowed any time strictly before startTime (no minimum advance restriction)
        if (!isAdmin) {
            if (!now.isBefore(reservation.getStartTime())) {
                auditEventLogger.reservationConflict(
                    reservation.getId(),
                    reservation.getSpace().getId(),
                    currentUser.getLogin(),
                    "reservation.already.started",
                    "Reservation has already started and cannot be cancelled by its owner"
                );
                throw DomainException.conflict(
                    ENTITY_NAME,
                    "reservation.already.started",
                    "Reservation has already started and cannot be cancelled by its owner"
                );
            }
        } else if (!isOwner) {
            // RN-16: Admin cancelling another user's reservation requires mandatory reason (>= 10 chars)
            if (StringUtils.isBlank(reason) || reason.trim().length() < MIN_ADMIN_REASON_LENGTH) {
                auditEventLogger.invalidReservation(
                    reservation.getSpace().getId(),
                    currentUser.getLogin(),
                    "reservation.cancellation.reason.required",
                    "Administrative cancellation requires a reason of at least " + MIN_ADMIN_REASON_LENGTH + " characters"
                );
                throw DomainException.badRequest(
                    ENTITY_NAME,
                    "reservation.cancellation.reason.required",
                    "Administrative cancellation requires a reason of at least " + MIN_ADMIN_REASON_LENGTH + " characters"
                );
            }
        }

        reservation.setStatus(ReservationStatus.CANCELLED);
        reservation.setCancelledBy(currentUser.getLogin());
        reservation.setCancelledAt(now);
        reservation.setCancellationReason(StringUtils.isNotBlank(reason) ? reason.trim() : null);

        Reservation saved = reservationRepository.save(reservation);
        auditEventLogger.reservationCancelled(
            saved.getId(),
            saved.getSpace().getId(),
            saved.getUser().getLogin(),
            currentUser.getLogin(),
            isAdmin && !isOwner
        );
        return reservationMapper.toDto(saved, now);
    }

    private Page<ReservationDTO> findFiltered(
        Long userId,
        Long spaceId,
        ReservationStatus status,
        Instant from,
        Instant to,
        Pageable pageable,
        Instant now
    ) {
        Specification<Reservation> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (userId != null) {
                predicates.add(cb.equal(root.get("user").get("id"), userId));
            }
            if (spaceId != null) {
                predicates.add(cb.equal(root.get("space").get("id"), spaceId));
            }
            if (status != null) {
                if (status == ReservationStatus.COMPLETED) {
                    predicates.add(
                        cb.or(
                            cb.equal(root.get("status"), ReservationStatus.COMPLETED),
                            cb.and(
                                cb.equal(root.get("status"), ReservationStatus.CONFIRMED),
                                cb.lessThanOrEqualTo(root.get("endTime"), now)
                            )
                        )
                    );
                } else if (status == ReservationStatus.CONFIRMED) {
                    predicates.add(
                        cb.and(cb.equal(root.get("status"), ReservationStatus.CONFIRMED), cb.greaterThan(root.get("endTime"), now))
                    );
                } else {
                    predicates.add(cb.equal(root.get("status"), status));
                }
            }
            if (from != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("endTime"), from));
            }
            if (to != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("startTime"), to));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        return reservationRepository.findAll(spec, pageable).map(r -> reservationMapper.toDto(r, now));
    }

    private void validatePurpose(String purpose, Long spaceId, String userLogin) {
        if (StringUtils.isBlank(purpose) || purpose.trim().length() < 5 || purpose.trim().length() > 250) {
            auditEventLogger.invalidReservation(
                spaceId,
                userLogin,
                "reservation.purpose.invalid",
                "Reservation purpose must be between 5 and 250 characters"
            );
            throw DomainException.badRequest(
                ENTITY_NAME,
                "reservation.purpose.invalid",
                "Reservation purpose must be between 5 and 250 characters"
            );
        }
    }

    private void validateTemporalRules(
        Instant startTime,
        Instant endTime,
        Instant now,
        boolean isAdmin,
        boolean isTeacher,
        Long spaceId,
        String userLogin
    ) {
        validateCoreTimeBounds(startTime, endTime, spaceId, userLogin);

        // RN-07: No reservations in the past
        if (!startTime.isAfter(now)) {
            auditEventLogger.invalidReservation(
                spaceId,
                userLogin,
                "reservation.time.in.past",
                "Reservation startTime must be in the future"
            );
            throw DomainException.badRequest(ENTITY_NAME, "reservation.time.in.past", "Reservation startTime must be in the future");
        }

        // RN-11: Configurable max advance booking window per role
        if (!isAdmin) {
            ApplicationProperties.Reservation cfg = applicationProperties.getReservation();
            ZoneId zone = ZoneId.of(cfg.getTimezone());
            LocalDate startDate = startTime.atZone(zone).toLocalDate();
            int maxAdvanceDays = isTeacher ? cfg.getProfessorMaxAdvanceDays() : cfg.getStudentMaxAdvanceDays();
            LocalDate today = now.atZone(zone).toLocalDate();
            LocalDate maxAllowedDate = today.plusDays(maxAdvanceDays);
            if (startDate.isAfter(maxAllowedDate)) {
                auditEventLogger.invalidReservation(
                    spaceId,
                    userLogin,
                    "reservation.advance.window.exceeded",
                    "Reservations cannot be scheduled more than " + maxAdvanceDays + " days in advance"
                );
                throw DomainException.badRequest(
                    ENTITY_NAME,
                    "reservation.advance.window.exceeded",
                    "Reservations cannot be scheduled more than " + maxAdvanceDays + " days in advance"
                );
            }
        }
    }

    private void validateCoreTimeBounds(Instant startTime, Instant endTime, Long spaceId, String userLogin) {
        // RN-06: startTime < endTime
        if (startTime == null || endTime == null || !startTime.isBefore(endTime)) {
            auditEventLogger.invalidReservation(
                spaceId,
                userLogin,
                "reservation.time.order.invalid",
                "Reservation startTime must be strictly before endTime"
            );
            throw DomainException.badRequest(
                ENTITY_NAME,
                "reservation.time.order.invalid",
                "Reservation startTime must be strictly before endTime"
            );
        }

        ApplicationProperties.Reservation cfg = applicationProperties.getReservation();
        ZoneId zone = ZoneId.of(cfg.getTimezone());
        ZonedDateTime zonedStart = startTime.atZone(zone);
        ZonedDateTime zonedEnd = endTime.atZone(zone);

        // RN-08: Exact 1-hour blocks (minute/second/nano == 0), min 1 hour, NO max duration cap
        if (!isExactHour(zonedStart) || !isExactHour(zonedEnd)) {
            auditEventLogger.invalidReservation(
                spaceId,
                userLogin,
                "reservation.time.granularity.invalid",
                "Reservations must start and end on exact 1-hour boundaries (:00)"
            );
            throw DomainException.badRequest(
                ENTITY_NAME,
                "reservation.time.granularity.invalid",
                "Reservations must start and end on exact 1-hour boundaries (:00)"
            );
        }

        // RN-10: Same calendar day within institutional hours [openingHour:00, closingHour:00] (08:00-21:00)
        if (!zonedStart.toLocalDate().equals(zonedEnd.toLocalDate())) {
            auditEventLogger.invalidReservation(
                spaceId,
                userLogin,
                "reservation.time.crosses.midnight",
                "Reservations must start and end on the same calendar day"
            );
            throw DomainException.badRequest(
                ENTITY_NAME,
                "reservation.time.crosses.midnight",
                "Reservations must start and end on the same calendar day"
            );
        }

        LocalTime opening = LocalTime.of(cfg.getOpeningHour(), 0);
        LocalTime closing = LocalTime.of(cfg.getClosingHour(), 0);
        if (zonedStart.toLocalTime().isBefore(opening) || zonedEnd.toLocalTime().isAfter(closing)) {
            auditEventLogger.invalidReservation(
                spaceId,
                userLogin,
                "reservation.time.outside.hours",
                "Reservations must fall within institutional hours (" + opening + " - " + closing + ")"
            );
            throw DomainException.badRequest(
                ENTITY_NAME,
                "reservation.time.outside.hours",
                "Reservations must fall within institutional hours (" + opening + " - " + closing + ")"
            );
        }
    }

    private boolean isExactHour(ZonedDateTime zdt) {
        return zdt.getMinute() == 0 && zdt.getSecond() == 0 && zdt.getNano() == 0;
    }

    private User getCurrentActiveUser() {
        String login = SecurityUtils.getCurrentUserLogin()
            .orElseThrow(() -> DomainException.forbidden(ENTITY_NAME, "user.unauthenticated", "Authenticated user not found"));
        User user = userRepository
            .findOneWithAuthoritiesByLogin(login)
            .orElseThrow(() -> DomainException.forbidden(ENTITY_NAME, "user.not.found", "Authenticated user does not exist"));

        // RN-12: Active account with valid business role required
        if (!user.isActivated()) {
            auditEventLogger.accessDenied(login, null, null, null, null, "user.inactive");
            throw DomainException.forbidden(ENTITY_NAME, "user.inactive", "User account is not active");
        }
        Set<String> roles = extractRoles(user);
        boolean hasValidRole =
            roles.contains(AuthoritiesConstants.ADMIN) ||
            roles.contains(AuthoritiesConstants.TEACHER) ||
            roles.contains(AuthoritiesConstants.STUDENT);
        if (!hasValidRole) {
            auditEventLogger.accessDenied(login, null, null, null, null, "user.role.invalid");
            throw DomainException.forbidden(ENTITY_NAME, "user.role.invalid", "User does not hold a valid AulaReserv role");
        }
        return user;
    }

    private Set<String> extractRoles(User user) {
        return user.getAuthorities().stream().map(Authority::getName).collect(Collectors.toSet());
    }

    private boolean isExclusionViolation(Throwable ex) {
        Throwable current = ex;
        while (current != null) {
            if (current instanceof SQLException sqlEx && POSTGRES_EXCLUSION_VIOLATION_STATE.equals(sqlEx.getSQLState())) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
