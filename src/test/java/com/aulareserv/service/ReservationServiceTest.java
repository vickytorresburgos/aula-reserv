package com.aulareserv.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.aulareserv.config.ApplicationProperties;
import com.aulareserv.domain.Authority;
import com.aulareserv.domain.Reservation;
import com.aulareserv.domain.Space;
import com.aulareserv.domain.User;
import com.aulareserv.domain.enumeration.ReservationStatus;
import com.aulareserv.domain.enumeration.SpaceStatus;
import com.aulareserv.domain.enumeration.SpaceType;
import com.aulareserv.repository.ReservationRepository;
import com.aulareserv.repository.SpaceRepository;
import com.aulareserv.repository.UserRepository;
import com.aulareserv.security.AuthoritiesConstants;
import com.aulareserv.service.dto.CreateReservationRequestDTO;
import com.aulareserv.service.dto.ReservationDTO;
import com.aulareserv.service.dto.SpaceAvailabilityDTO;
import com.aulareserv.service.error.DomainException;
import com.aulareserv.service.logging.AuditEventLogger;
import com.aulareserv.service.mapper.ReservationMapper;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

@ExtendWith(MockitoExtension.class)
class ReservationServiceTest {

    private static final ZoneId AR_ZONE = ZoneId.of("America/Argentina/Buenos_Aires");
    // 2026-12-10 10:00 America/Argentina/Buenos_Aires -> 13:00Z
    private static final Instant FIXED_NOW = ZonedDateTime.of(2026, 12, 10, 10, 0, 0, 0, AR_ZONE).toInstant();

    @Mock
    private ReservationRepository reservationRepository;

    @Mock
    private SpaceRepository spaceRepository;

    @Mock
    private UserRepository userRepository;

    private ReservationService reservationService;

    @BeforeEach
    void setUp() {
        ApplicationProperties props = new ApplicationProperties();
        reservationService = new ReservationService(
            reservationRepository,
            spaceRepository,
            userRepository,
            Mappers.getMapper(ReservationMapper.class),
            props,
            Clock.fixed(FIXED_NOW, AR_ZONE),
            new AuditEventLogger()
        );
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private Instant arTime(int day, int hour, int minute) {
        return ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, AR_ZONE).toInstant();
    }

    private User buildUser(Long id, String login, String role, boolean activated) {
        User u = new User();
        u.setId(id);
        u.setLogin(login);
        u.setActivated(activated);
        Authority a = new Authority();
        a.setName(role);
        u.setAuthorities(Set.of(a));
        SecurityContextHolder.getContext()
            .setAuthentication(new UsernamePasswordAuthenticationToken(login, "pw", List.of(new SimpleGrantedAuthority(role))));
        when(userRepository.findOneWithAuthoritiesByLogin(login)).thenReturn(Optional.of(u));
        return u;
    }

    private Space buildSpace(Long id, String code, SpaceStatus status, boolean professorOnly, boolean requiresApproval) {
        return new Space()
            .id(id)
            .code(code)
            .name("Space " + code)
            .type(SpaceType.STUDY_ROOM)
            .location("Edificio A")
            .capacity(20)
            .status(status)
            .professorOnly(professorOnly)
            .requiresApproval(requiresApproval);
    }

    private CreateReservationRequestDTO request(Long spaceId, Instant start, Instant end, String purpose) {
        CreateReservationRequestDTO dto = new CreateReservationRequestDTO();
        dto.setSpaceId(spaceId);
        dto.setStartTime(start);
        dto.setEndTime(end);
        dto.setPurpose(purpose);
        return dto;
    }

    @Test
    void createShouldAlwaysStartAsPendingAndAllowFullDayDuration() {
        buildUser(3L, "student", AuthoritiesConstants.STUDENT, true);
        Space space = buildSpace(1L, "SALA-01", SpaceStatus.AVAILABLE, false, false);
        when(spaceRepository.findById(1L)).thenReturn(Optional.of(space));
        when(reservationRepository.countActiveFutureByUserId(eq(3L), any(), eq(FIXED_NOW))).thenReturn(0L);
        when(reservationRepository.existsOverlappingForUser(eq(3L), any(), any(), any())).thenReturn(false);
        when(reservationRepository.existsOverlappingForSpace(eq(1L), any(), any(), any())).thenReturn(false);
        when(reservationRepository.saveAndFlush(any(Reservation.class))).thenAnswer(inv -> {
            Reservation r = inv.getArgument(0);
            r.setId(50L);
            return r;
        });

        // 08:00 to 21:00 = 13 hours (no max duration cap, always starts PENDING)
        ReservationDTO created = reservationService.create(
            request(1L, arTime(11, 8, 0), arTime(11, 21, 0), "Jornada completa de estudio grupal")
        );

        assertThat(created.getId()).isEqualTo(50L);
        assertThat(created.getStatus()).isEqualTo(ReservationStatus.PENDING);
        assertThat(created.getUserLogin()).isEqualTo("student");
    }

    @Test
    void createShouldAlsoStartAsPendingForAdmin() {
        buildUser(1L, "admin", AuthoritiesConstants.ADMIN, true);
        Space aud = buildSpace(2L, "AUD-01", SpaceStatus.AVAILABLE, true, true);
        when(spaceRepository.findById(2L)).thenReturn(Optional.of(aud));
        when(reservationRepository.existsOverlappingForSpace(eq(2L), any(), any(), any())).thenReturn(false);
        when(reservationRepository.saveAndFlush(any(Reservation.class))).thenAnswer(inv -> {
            Reservation r = inv.getArgument(0);
            r.setId(52L);
            return r;
        });

        ReservationDTO created = reservationService.create(
            request(2L, arTime(11, 14, 0), arTime(11, 16, 0), "Acto institucional universitario")
        );

        assertThat(created.getStatus()).isEqualTo(ReservationStatus.PENDING);
    }

    @Test
    void createShouldRejectInvalidDatesAndTimesWith400() {
        buildUser(3L, "student", AuthoritiesConstants.STUDENT, true);

        // startTime == endTime (RN-06)
        assertThatThrownBy(() -> reservationService.create(request(1L, arTime(11, 12, 0), arTime(11, 12, 0), "Motivo valido")))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getStatusCode()).isEqualTo(400));

        // Past startTime (RN-07)
        assertThatThrownBy(() -> reservationService.create(request(1L, arTime(10, 9, 0), arTime(10, 10, 0), "Motivo valido")))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(400);
                assertThat(de.getErrorKey()).isEqualTo("reservation.time.in.past");
            });

        // Non-hourly block :30 (RN-08)
        assertThatThrownBy(() -> reservationService.create(request(1L, arTime(11, 10, 30), arTime(11, 11, 30), "Motivo valido")))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(400);
                assertThat(de.getErrorKey()).isEqualTo("reservation.time.granularity.invalid");
            });

        // Outside institutional hours 08:00-21:00 (RN-10)
        assertThatThrownBy(() -> reservationService.create(request(1L, arTime(11, 7, 0), arTime(11, 9, 0), "Motivo valido")))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(400);
                assertThat(de.getErrorKey()).isEqualTo("reservation.time.outside.hours");
            });

        assertThatThrownBy(() -> reservationService.create(request(1L, arTime(11, 20, 0), arTime(11, 22, 0), "Motivo valido")))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getStatusCode()).isEqualTo(400));

        // Exceeds student 7-day advance window (RN-11)
        assertThatThrownBy(() -> reservationService.create(request(1L, arTime(18, 10, 0), arTime(18, 11, 0), "Motivo valido")))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(400);
                assertThat(de.getErrorKey()).isEqualTo("reservation.advance.window.exceeded");
            });
    }

    @Test
    void createShouldReturn403ForInactiveUserOrProfessorOnlySpace() {
        buildUser(3L, "inactive", AuthoritiesConstants.STUDENT, false);
        assertThatThrownBy(() -> reservationService.create(request(1L, arTime(11, 10, 0), arTime(11, 11, 0), "Motivo valido")))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getStatusCode()).isEqualTo(403));

        buildUser(3L, "student", AuthoritiesConstants.STUDENT, true);
        Space lab = buildSpace(4L, "LAB-01", SpaceStatus.AVAILABLE, true, false);
        when(spaceRepository.findById(4L)).thenReturn(Optional.of(lab));

        assertThatThrownBy(() -> reservationService.create(request(4L, arTime(11, 10, 0), arTime(11, 11, 0), "Motivo valido")))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(403);
                assertThat(de.getErrorKey()).isEqualTo("space.professor.only");
            });
    }

    @Test
    void createShouldReturn409ForQuotaExceededOrConfirmedOverlap() {
        buildUser(3L, "student", AuthoritiesConstants.STUDENT, true);
        Space space = buildSpace(1L, "SALA-01", SpaceStatus.AVAILABLE, false, false);
        when(spaceRepository.findById(1L)).thenReturn(Optional.of(space));
        when(reservationRepository.countActiveFutureByUserId(eq(3L), any(), eq(FIXED_NOW))).thenReturn(2L);

        assertThatThrownBy(() -> reservationService.create(request(1L, arTime(11, 10, 0), arTime(11, 11, 0), "Motivo valido")))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(409);
                assertThat(de.getErrorKey()).isEqualTo("reservation.limit.exceeded");
            });

        when(reservationRepository.countActiveFutureByUserId(eq(3L), any(), eq(FIXED_NOW))).thenReturn(0L);
        when(reservationRepository.existsOverlappingForUser(eq(3L), any(), any(), any())).thenReturn(false);
        when(reservationRepository.existsOverlappingForSpace(eq(1L), eq(Set.of(ReservationStatus.CONFIRMED)), any(), any())).thenReturn(
            true
        );

        assertThatThrownBy(() -> reservationService.create(request(1L, arTime(11, 10, 0), arTime(11, 11, 0), "Motivo valido")))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(409);
                assertThat(de.getErrorKey()).isEqualTo("reservation.overlap");
            });
    }

    @Test
    void approveShouldAcquirePessimisticLockRevalidateConditionsAndConfirm() {
        User owner = new User();
        owner.setId(2L);
        owner.setLogin("teacher");
        owner.setActivated(true);
        Authority teacherAuth = new Authority();
        teacherAuth.setName(AuthoritiesConstants.TEACHER);
        owner.setAuthorities(Set.of(teacherAuth));

        buildUser(1L, "admin", AuthoritiesConstants.ADMIN, true);
        Space aud = buildSpace(2L, "AUD-01", SpaceStatus.AVAILABLE, true, true);

        Reservation pending = new Reservation()
            .id(90L)
            .space(aud)
            .user(owner)
            .startTime(arTime(11, 14, 0))
            .endTime(arTime(11, 16, 0))
            .status(ReservationStatus.PENDING)
            .purpose("Conferencia anual");

        when(reservationRepository.findSpaceIdById(90L)).thenReturn(Optional.of(2L));
        when(spaceRepository.findByIdForUpdate(2L)).thenReturn(Optional.of(aud));
        when(reservationRepository.findWithDetailsById(90L)).thenReturn(Optional.of(pending));
        when(reservationRepository.existsOverlappingForSpace(eq(2L), eq(Set.of(ReservationStatus.CONFIRMED)), any(), any())).thenReturn(
            false
        );
        when(reservationRepository.existsOverlappingForUser(eq(2L), eq(Set.of(ReservationStatus.CONFIRMED)), any(), any())).thenReturn(
            false
        );
        when(reservationRepository.saveAndFlush(pending)).thenReturn(pending);

        ReservationDTO approved = reservationService.approve(90L);

        verify(spaceRepository).findByIdForUpdate(2L);
        assertThat(approved.getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
        assertThat(approved.getReviewedBy()).isEqualTo("admin");
        assertThat(approved.getReviewedAt()).isEqualTo(FIXED_NOW);
    }

    @Test
    void approveShouldRejectWith409WhenSpaceUnavailableOrOverlappingConfirmedOrPostgres23P01() {
        User owner = new User();
        owner.setId(2L);
        owner.setLogin("teacher");
        owner.setActivated(true);
        Authority teacherAuth = new Authority();
        teacherAuth.setName(AuthoritiesConstants.TEACHER);
        owner.setAuthorities(Set.of(teacherAuth));

        buildUser(1L, "admin", AuthoritiesConstants.ADMIN, true);
        Space maintSpace = buildSpace(2L, "AUD-01", SpaceStatus.MAINTENANCE, true, true);
        Reservation pending = new Reservation()
            .id(91L)
            .space(maintSpace)
            .user(owner)
            .startTime(arTime(11, 14, 0))
            .endTime(arTime(11, 16, 0))
            .status(ReservationStatus.PENDING)
            .purpose("Conferencia anual");

        when(reservationRepository.findSpaceIdById(91L)).thenReturn(Optional.of(2L));
        when(spaceRepository.findByIdForUpdate(2L)).thenReturn(Optional.of(maintSpace));
        when(reservationRepository.findWithDetailsById(91L)).thenReturn(Optional.of(pending));

        assertThatThrownBy(() -> reservationService.approve(91L))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(409);
                assertThat(de.getErrorKey()).isEqualTo("space.unavailable");
            });

        // Now AVAILABLE, but overlapping CONFIRMED already exists -> 409
        maintSpace.setStatus(SpaceStatus.AVAILABLE);
        when(reservationRepository.existsOverlappingForSpace(eq(2L), eq(Set.of(ReservationStatus.CONFIRMED)), any(), any())).thenReturn(
            true
        );

        assertThatThrownBy(() -> reservationService.approve(91L))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(409);
                assertThat(de.getErrorKey()).isEqualTo("reservation.overlap");
            });

        // Now overlap query returns false, but PostgreSQL 23P01 fires on flush -> 409
        when(reservationRepository.existsOverlappingForSpace(eq(2L), eq(Set.of(ReservationStatus.CONFIRMED)), any(), any())).thenReturn(
            false
        );
        when(reservationRepository.existsOverlappingForUser(eq(2L), eq(Set.of(ReservationStatus.CONFIRMED)), any(), any())).thenReturn(
            false
        );
        SQLException pgExclusion = new SQLException("exclusion constraint violated", "23P01");
        when(reservationRepository.saveAndFlush(any(Reservation.class))).thenThrow(
            new DataIntegrityViolationException("exclusion", pgExclusion)
        );

        assertThatThrownBy(() -> reservationService.approve(91L))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(409);
                assertThat(de.getErrorKey()).isEqualTo("reservation.overlap");
            });
    }

    @Test
    void rejectShouldRequireReasonAndTransitionPendingToRejected() {
        User owner = new User();
        owner.setId(2L);
        owner.setLogin("teacher");
        buildUser(1L, "admin", AuthoritiesConstants.ADMIN, true);
        Space aud = buildSpace(2L, "AUD-01", SpaceStatus.AVAILABLE, true, true);
        Reservation pending = new Reservation()
            .id(92L)
            .space(aud)
            .user(owner)
            .startTime(arTime(11, 16, 0))
            .endTime(arTime(11, 18, 0))
            .status(ReservationStatus.PENDING)
            .purpose("Evento externo");
        when(reservationRepository.findWithDetailsById(92L)).thenReturn(Optional.of(pending));

        assertThatThrownBy(() -> reservationService.reject(92L, "no"))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getStatusCode()).isEqualTo(400));

        when(reservationRepository.save(pending)).thenReturn(pending);
        ReservationDTO rejected = reservationService.reject(92L, "Auditorio reservado para acto institucional");
        assertThat(rejected.getStatus()).isEqualTo(ReservationStatus.REJECTED);
        assertThat(rejected.getReviewReason()).isEqualTo("Auditorio reservado para acto institucional");
        assertThat(rejected.getReviewedBy()).isEqualTo("admin");
    }

    @Test
    void cancelShouldAllowOwnerAnyTimeBeforeStartWithoutCutoffAndRequireReasonForAdmin() {
        User owner = buildUser(3L, "student", AuthoritiesConstants.STUDENT, true);
        Space space = buildSpace(1L, "SALA-01", SpaceStatus.AVAILABLE, false, false);
        Reservation res = new Reservation()
            .id(77L)
            .space(space)
            .user(owner)
            .startTime(FIXED_NOW.plusSeconds(60))
            .endTime(FIXED_NOW.plusSeconds(3660))
            .status(ReservationStatus.CONFIRMED)
            .purpose("Estudio previo");
        when(reservationRepository.findWithDetailsById(77L)).thenReturn(Optional.of(res));
        when(reservationRepository.save(res)).thenReturn(res);

        ReservationDTO cancelled = reservationService.cancel(77L, null);
        assertThat(cancelled.getStatus()).isEqualTo(ReservationStatus.CANCELLED);

        // Non-owner -> 403
        buildUser(99L, "other-student", AuthoritiesConstants.STUDENT, true);
        assertThatThrownBy(() -> reservationService.cancel(77L, null))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getStatusCode()).isEqualTo(403));

        // Admin cancelling another user's reservation without reason -> 400
        res.setStatus(ReservationStatus.CONFIRMED);
        buildUser(1L, "admin", AuthoritiesConstants.ADMIN, true);
        assertThatThrownBy(() -> reservationService.cancel(77L, "corto"))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getStatusCode()).isEqualTo(400));

        ReservationDTO adminCancelled = reservationService.cancel(77L, "Mantenimiento electrico de emergencia");
        assertThat(adminCancelled.getStatus()).isEqualTo(ReservationStatus.CANCELLED);
        assertThat(adminCancelled.getCancelledBy()).isEqualTo("admin");
    }

    @Test
    void isSpaceAvailableShouldValidateRangeAndQueryConfirmedOnly() {
        Instant s = arTime(11, 10, 0);
        Instant e = arTime(11, 11, 0);
        when(reservationRepository.existsOverlappingForSpace(1L, Set.of(ReservationStatus.CONFIRMED), s, e)).thenReturn(false);

        assertThat(reservationService.isSpaceAvailable(1L, s, e)).isTrue();
        assertThatThrownBy(() -> reservationService.isSpaceAvailable(1L, e, s))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getStatusCode()).isEqualTo(400));
    }

    @Test
    void createShouldRejectUnavailableSpaceAndMissingSpaceRn03() {
        // Arrange
        buildUser(3L, "student", AuthoritiesConstants.STUDENT, true);
        Space maintSpace = buildSpace(10L, "LAB-MNT", SpaceStatus.MAINTENANCE, false, false);
        Space inactiveSpace = buildSpace(11L, "LAB-INA", SpaceStatus.INACTIVE, false, false);
        when(spaceRepository.findById(10L)).thenReturn(Optional.of(maintSpace));
        when(spaceRepository.findById(11L)).thenReturn(Optional.of(inactiveSpace));
        when(spaceRepository.findById(999L)).thenReturn(Optional.empty());

        // Act & Assert: MAINTENANCE -> 409
        assertThatThrownBy(() -> reservationService.create(request(10L, arTime(11, 10, 0), arTime(11, 11, 0), "Practica de laboratorio")))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(409);
                assertThat(de.getErrorKey()).isEqualTo("space.unavailable");
            });

        // Act & Assert: INACTIVE -> 409
        assertThatThrownBy(() -> reservationService.create(request(11L, arTime(11, 10, 0), arTime(11, 11, 0), "Practica de laboratorio")))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(409);
                assertThat(de.getErrorKey()).isEqualTo("space.unavailable");
            });

        // Act & Assert: missing space -> 404
        assertThatThrownBy(() -> reservationService.create(request(999L, arTime(11, 10, 0), arTime(11, 11, 0), "Practica de laboratorio")))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(404);
                assertThat(de.getErrorKey()).isEqualTo("space.not.found");
            });
    }

    @Test
    void createShouldRejectEdgeTemporalViolationsAndInvalidPurposeRn06Rn07Rn08Rn10Rn18() {
        // Arrange
        buildUser(3L, "student", AuthoritiesConstants.STUDENT, true);

        // Act & Assert: blank, too short, and too long purpose (RN-18)
        assertThatThrownBy(() -> reservationService.create(request(1L, arTime(11, 10, 0), arTime(11, 11, 0), "   ")))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getErrorKey()).isEqualTo("reservation.purpose.invalid"));
        assertThatThrownBy(() -> reservationService.create(request(1L, arTime(11, 10, 0), arTime(11, 11, 0), "abc")))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getErrorKey()).isEqualTo("reservation.purpose.invalid"));
        assertThatThrownBy(() -> reservationService.create(request(1L, arTime(11, 10, 0), arTime(11, 11, 0), "x".repeat(251))))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getErrorKey()).isEqualTo("reservation.purpose.invalid"));

        // Act & Assert: startTime == FIXED_NOW exact boundary is not strictly in future (RN-07)
        assertThatThrownBy(() -> reservationService.create(request(1L, FIXED_NOW, arTime(10, 11, 0), "Motivo valido")))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(400);
                assertThat(de.getErrorKey()).isEqualTo("reservation.time.in.past");
            });

        // Act & Assert: startTime > endTime and null bounds (RN-06)
        assertThatThrownBy(() -> reservationService.create(request(1L, arTime(11, 14, 0), arTime(11, 12, 0), "Motivo valido")))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getErrorKey()).isEqualTo("reservation.time.order.invalid"));
        assertThatThrownBy(() -> reservationService.create(request(1L, null, arTime(11, 12, 0), "Motivo valido")))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getErrorKey()).isEqualTo("reservation.time.order.invalid"));

        // Act & Assert: endTime not aligned to :00 (10:00-10:30) and non-zero seconds (RN-08)
        assertThatThrownBy(() -> reservationService.create(request(1L, arTime(11, 10, 0), arTime(11, 10, 30), "Motivo valido")))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getErrorKey()).isEqualTo("reservation.time.granularity.invalid"));
        assertThatThrownBy(() ->
            reservationService.create(request(1L, arTime(11, 10, 0).plusSeconds(15), arTime(11, 11, 0), "Motivo valido"))
        )
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getErrorKey()).isEqualTo("reservation.time.granularity.invalid"));

        // Act & Assert: crosses midnight (RN-10)
        assertThatThrownBy(() -> reservationService.create(request(1L, arTime(11, 20, 0), arTime(12, 9, 0), "Motivo valido")))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(400);
                assertThat(de.getErrorKey()).isEqualTo("reservation.time.crosses.midnight");
            });
    }

    @Test
    void createShouldEnforceAdvanceWindowPerRoleAndAllowTeacherOnProfessorOnlySpaceRn11Rn13() {
        // Arrange: Teacher books professor_only space at exactly +30 days (allowed) vs +31 days (rejected)
        buildUser(2L, "teacher", AuthoritiesConstants.TEACHER, true);
        Space lab = buildSpace(4L, "LAB-01", SpaceStatus.AVAILABLE, true, true);
        Instant day30Start = ZonedDateTime.of(2026, 12, 10, 10, 0, 0, 0, AR_ZONE).plusDays(30).toInstant();
        Instant day30End = ZonedDateTime.of(2026, 12, 10, 12, 0, 0, 0, AR_ZONE).plusDays(30).toInstant();
        Instant day31Start = ZonedDateTime.of(2026, 12, 10, 10, 0, 0, 0, AR_ZONE).plusDays(31).toInstant();
        Instant day31End = ZonedDateTime.of(2026, 12, 10, 12, 0, 0, 0, AR_ZONE).plusDays(31).toInstant();

        when(spaceRepository.findById(4L)).thenReturn(Optional.of(lab));
        when(reservationRepository.countActiveFutureByUserId(eq(2L), any(), eq(FIXED_NOW))).thenReturn(4L);
        when(reservationRepository.existsOverlappingForUser(eq(2L), any(), any(), any())).thenReturn(false);
        when(reservationRepository.existsOverlappingForSpace(eq(4L), any(), any(), any())).thenReturn(false);
        when(reservationRepository.saveAndFlush(any(Reservation.class))).thenAnswer(inv -> {
            Reservation r = inv.getArgument(0);
            r.setId(60L);
            return r;
        });

        // Act: Teacher allowed on professor_only at +30 days
        ReservationDTO teacherCreated = reservationService.create(request(4L, day30Start, day30End, "Clase practica de quimica"));

        // Assert
        assertThat(teacherCreated.getId()).isEqualTo(60L);
        assertThat(teacherCreated.getStatus()).isEqualTo(ReservationStatus.PENDING);

        // Act & Assert: Teacher rejected at +31 days (RN-11)
        assertThatThrownBy(() -> reservationService.create(request(4L, day31Start, day31End, "Clase fuera de ventana")))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(400);
                assertThat(de.getErrorKey()).isEqualTo("reservation.advance.window.exceeded");
            });

        // Arrange & Act: Admin has no advance window cap (+60 days allowed)
        buildUser(1L, "admin", AuthoritiesConstants.ADMIN, true);
        Instant day60Start = ZonedDateTime.of(2026, 12, 10, 10, 0, 0, 0, AR_ZONE).plusDays(60).toInstant();
        Instant day60End = ZonedDateTime.of(2026, 12, 10, 11, 0, 0, 0, AR_ZONE).plusDays(60).toInstant();
        ReservationDTO adminCreated = reservationService.create(request(4L, day60Start, day60End, "Evento planificado anual"));

        // Assert
        assertThat(adminCreated.getStatus()).isEqualTo(ReservationStatus.PENDING);
        verify(reservationRepository, never()).countActiveFutureByUserId(eq(1L), any(), any());
    }

    @Test
    void createShouldEnforceTeacherQuotaAndUserSelfOverlapAcrossSpacesRn14() {
        // Arrange: Teacher at quota limit (5)
        buildUser(2L, "teacher", AuthoritiesConstants.TEACHER, true);
        Space space = buildSpace(1L, "AULA-01", SpaceStatus.AVAILABLE, false, false);
        when(spaceRepository.findById(1L)).thenReturn(Optional.of(space));
        when(reservationRepository.countActiveFutureByUserId(eq(2L), any(), eq(FIXED_NOW))).thenReturn(5L);

        // Act & Assert: teacher quota exceeded -> 409
        assertThatThrownBy(() -> reservationService.create(request(1L, arTime(11, 10, 0), arTime(11, 11, 0), "Clase extra")))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(409);
                assertThat(de.getErrorKey()).isEqualTo("reservation.limit.exceeded");
            });

        // Arrange: Below quota, but user already has a confirmed overlapping reservation in another space
        when(reservationRepository.countActiveFutureByUserId(eq(2L), any(), eq(FIXED_NOW))).thenReturn(1L);
        when(reservationRepository.existsOverlappingForUser(eq(2L), eq(Set.of(ReservationStatus.CONFIRMED)), any(), any())).thenReturn(
            true
        );

        // Act & Assert: user self-overlap -> 409
        assertThatThrownBy(() -> reservationService.create(request(1L, arTime(11, 10, 0), arTime(11, 11, 0), "Clase simultanea")))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(409);
                assertThat(de.getErrorKey()).isEqualTo("reservation.user.overlap");
            });
    }

    @Test
    void createShouldRejectMissingAuthMissingUserAndLegacyRoleUserRn12() {
        // Arrange & Act & Assert: empty SecurityContext -> 403 user.unauthenticated
        SecurityContextHolder.clearContext();
        assertThatThrownBy(() -> reservationService.create(request(1L, arTime(11, 10, 0), arTime(11, 11, 0), "Sin sesion")))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(403);
                assertThat(de.getErrorKey()).isEqualTo("user.unauthenticated");
            });

        // Arrange & Act & Assert: principal not found in repository -> 403 user.not.found
        SecurityContextHolder.getContext()
            .setAuthentication(
                new UsernamePasswordAuthenticationToken("ghost", "pw", List.of(new SimpleGrantedAuthority(AuthoritiesConstants.STUDENT)))
            );
        when(userRepository.findOneWithAuthoritiesByLogin("ghost")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> reservationService.create(request(1L, arTime(11, 10, 0), arTime(11, 11, 0), "Usuario borrado")))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(403);
                assertThat(de.getErrorKey()).isEqualTo("user.not.found");
            });

        // Arrange & Act & Assert: legacy ROLE_USER only -> 403 user.role.invalid
        buildUser(50L, "legacy", "ROLE_USER", true);
        assertThatThrownBy(() -> reservationService.create(request(1L, arTime(11, 10, 0), arTime(11, 11, 0), "Rol invalido")))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(403);
                assertThat(de.getErrorKey()).isEqualTo("user.role.invalid");
            });
    }

    @Test
    void approveShouldCoverAllRevalidationFailureBranchesAndNonExclusionExceptionRn19Rn21() {
        // Arrange
        buildUser(1L, "admin", AuthoritiesConstants.ADMIN, true);
        Space space = buildSpace(2L, "AUD-01", SpaceStatus.AVAILABLE, true, true);
        User owner = new User();
        owner.setId(2L);
        owner.setLogin("teacher");
        owner.setActivated(true);
        Authority teacherAuth = new Authority();
        teacherAuth.setName(AuthoritiesConstants.TEACHER);
        owner.setAuthorities(Set.of(teacherAuth));

        // 1. Not found -> 404
        when(reservationRepository.findSpaceIdById(404L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> reservationService.approve(404L))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getStatusCode()).isEqualTo(404));

        // 2. Non-PENDING status (already CANCELLED) -> 409 reservation.not.pending
        Reservation res = new Reservation()
            .id(95L)
            .space(space)
            .user(owner)
            .startTime(arTime(11, 14, 0))
            .endTime(arTime(11, 16, 0))
            .status(ReservationStatus.CANCELLED)
            .purpose("Estado terminal");
        when(reservationRepository.findSpaceIdById(95L)).thenReturn(Optional.of(2L));
        when(spaceRepository.findByIdForUpdate(2L)).thenReturn(Optional.of(space));
        when(reservationRepository.findWithDetailsById(95L)).thenReturn(Optional.of(res));

        assertThatThrownBy(() -> reservationService.approve(95L))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(409);
                assertThat(de.getErrorKey()).isEqualTo("reservation.not.pending");
            });

        // 3. Inactive owner -> 409 user.inactive
        res.setStatus(ReservationStatus.PENDING);
        owner.setActivated(false);
        assertThatThrownBy(() -> reservationService.approve(95L))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(409);
                assertThat(de.getErrorKey()).isEqualTo("user.inactive");
            });

        // 4. Already started (startTime <= FIXED_NOW) -> 409 reservation.already.started
        owner.setActivated(true);
        res.setStartTime(FIXED_NOW);
        res.setEndTime(arTime(10, 12, 0));
        assertThatThrownBy(() -> reservationService.approve(95L))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(409);
                assertThat(de.getErrorKey()).isEqualTo("reservation.already.started");
            });

        // 5. User already has overlapping CONFIRMED reservation in another space -> 409 reservation.user.overlap
        res.setStartTime(arTime(11, 14, 0));
        res.setEndTime(arTime(11, 16, 0));
        when(reservationRepository.existsOverlappingForSpace(eq(2L), eq(Set.of(ReservationStatus.CONFIRMED)), any(), any())).thenReturn(
            false
        );
        when(reservationRepository.existsOverlappingForUser(eq(2L), eq(Set.of(ReservationStatus.CONFIRMED)), any(), any())).thenReturn(
            true
        );
        assertThatThrownBy(() -> reservationService.approve(95L))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(409);
                assertThat(de.getErrorKey()).isEqualTo("reservation.user.overlap");
            });

        // 6. Non-23P01 DataIntegrityViolationException must propagate unchanged
        when(reservationRepository.existsOverlappingForUser(eq(2L), eq(Set.of(ReservationStatus.CONFIRMED)), any(), any())).thenReturn(
            false
        );
        DataIntegrityViolationException otherDbEx = new DataIntegrityViolationException("fk error", new SQLException("fk", "23503"));
        when(reservationRepository.saveAndFlush(res)).thenThrow(otherDbEx);
        assertThatThrownBy(() -> reservationService.approve(95L)).isSameAs(otherDbEx);
    }

    @Test
    void rejectShouldRejectNonPendingExpiredAndMissingReservationsRn19Rn21() {
        // Arrange
        buildUser(1L, "admin", AuthoritiesConstants.ADMIN, true);
        Space space = buildSpace(2L, "AUD-01", SpaceStatus.AVAILABLE, true, true);
        User owner = new User();
        owner.setId(2L);
        owner.setLogin("teacher");

        when(reservationRepository.findWithDetailsById(404L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> reservationService.reject(404L, "Motivo suficientemente largo"))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getStatusCode()).isEqualTo(404));

        // Blank reason -> 400
        assertThatThrownBy(() -> reservationService.reject(93L, "   "))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getStatusCode()).isEqualTo(400));

        // Already CONFIRMED -> 409 reservation.not.pending
        Reservation res = new Reservation()
            .id(93L)
            .space(space)
            .user(owner)
            .startTime(arTime(11, 14, 0))
            .endTime(arTime(11, 16, 0))
            .status(ReservationStatus.CONFIRMED)
            .purpose("Ya aprobada");
        when(reservationRepository.findWithDetailsById(93L)).thenReturn(Optional.of(res));
        assertThatThrownBy(() -> reservationService.reject(93L, "Motivo suficientemente largo"))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(409);
                assertThat(de.getErrorKey()).isEqualTo("reservation.not.pending");
            });

        // Expired PENDING (startTime <= FIXED_NOW) -> 409 reservation.already.started
        res.setStatus(ReservationStatus.PENDING);
        res.setStartTime(FIXED_NOW.minusSeconds(60));
        assertThatThrownBy(() -> reservationService.reject(93L, "Motivo suficientemente largo"))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(409);
                assertThat(de.getErrorKey()).isEqualTo("reservation.already.started");
            });
    }

    @Test
    void cancelShouldRejectAlreadyStartedOwnerAndTerminalStatesAndAllowAdminInProgressContingencyRn15Rn16Rn19() {
        // Arrange
        User owner = buildUser(3L, "student", AuthoritiesConstants.STUDENT, true);
        Space space = buildSpace(1L, "SALA-01", SpaceStatus.AVAILABLE, false, false);
        Reservation inProgress = new Reservation()
            .id(78L)
            .space(space)
            .user(owner)
            .startTime(FIXED_NOW.minusSeconds(600))
            .endTime(FIXED_NOW.plusSeconds(3000))
            .status(ReservationStatus.CONFIRMED)
            .purpose("Clase en curso");
        when(reservationRepository.findWithDetailsById(78L)).thenReturn(Optional.of(inProgress));
        when(reservationRepository.findWithDetailsById(404L)).thenReturn(Optional.empty());

        // Act & Assert: missing reservation -> 404
        assertThatThrownBy(() -> reservationService.cancel(404L, null))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getStatusCode()).isEqualTo(404));

        // Act & Assert: owner cannot cancel once startTime has passed (RN-15) -> 409
        assertThatThrownBy(() -> reservationService.cancel(78L, null))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(409);
                assertThat(de.getErrorKey()).isEqualTo("reservation.already.started");
            });

        // Act & Assert: Admin CAN cancel in-progress reservation with reason >= 10 chars (RN-16 contingency)
        buildUser(1L, "admin", AuthoritiesConstants.ADMIN, true);
        when(reservationRepository.save(inProgress)).thenReturn(inProgress);
        ReservationDTO contingencyCancelled = reservationService.cancel(78L, "Evacuacion preventiva del edificio");
        assertThat(contingencyCancelled.getStatus()).isEqualTo(ReservationStatus.CANCELLED);
        assertThat(contingencyCancelled.getCancellationReason()).isEqualTo("Evacuacion preventiva del edificio");

        // Act & Assert: Already CANCELLED (terminal state, RN-19) -> 409 reservation.not.cancellable
        assertThatThrownBy(() -> reservationService.cancel(78L, "Intento sobre estado terminal"))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(409);
                assertThat(de.getErrorKey()).isEqualTo("reservation.not.cancellable");
            });

        // Act & Assert: Derived COMPLETED (CONFIRMED with endTime <= FIXED_NOW, RN-19) -> 409 reservation.not.cancellable
        Reservation completed = new Reservation()
            .id(79L)
            .space(space)
            .user(owner)
            .startTime(arTime(9, 10, 0))
            .endTime(arTime(9, 12, 0))
            .status(ReservationStatus.CONFIRMED)
            .purpose("Reserva finalizada ayer");
        when(reservationRepository.findWithDetailsById(79L)).thenReturn(Optional.of(completed));
        assertThatThrownBy(() -> reservationService.cancel(79L, "Intento cancelar completada"))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(409);
                assertThat(de.getErrorKey()).isEqualTo("reservation.not.cancellable");
            });

        // Act & Assert: Admin cancelling OWN reservation does not require a reason
        User admin = buildUser(1L, "admin", AuthoritiesConstants.ADMIN, true);
        Reservation adminOwn = new Reservation()
            .id(80L)
            .space(space)
            .user(admin)
            .startTime(arTime(11, 10, 0))
            .endTime(arTime(11, 11, 0))
            .status(ReservationStatus.PENDING)
            .purpose("Reunion interna");
        when(reservationRepository.findWithDetailsById(80L)).thenReturn(Optional.of(adminOwn));
        when(reservationRepository.save(adminOwn)).thenReturn(adminOwn);
        ReservationDTO adminOwnCancelled = reservationService.cancel(80L, null);
        assertThat(adminOwnCancelled.getStatus()).isEqualTo(ReservationStatus.CANCELLED);
        assertThat(adminOwnCancelled.getCancellationReason()).isNull();
    }

    @Test
    @SuppressWarnings("unchecked")
    void findOneFindMyFindAllAdminAndGetSpaceAvailabilityShouldEnforceOwnershipVisibilityAndClock() {
        // Arrange
        User student = buildUser(3L, "student", AuthoritiesConstants.STUDENT, true);
        Space space = buildSpace(1L, "SALA-01", SpaceStatus.AVAILABLE, false, false);
        Space maint = buildSpace(2L, "LAB-M", SpaceStatus.MAINTENANCE, false, false);
        Reservation pastConfirmed = new Reservation()
            .id(81L)
            .space(space)
            .user(student)
            .startTime(arTime(9, 10, 0))
            .endTime(arTime(9, 12, 0))
            .status(ReservationStatus.CONFIRMED)
            .purpose("Clase pasada");
        when(reservationRepository.findWithDetailsById(81L)).thenReturn(Optional.of(pastConfirmed));
        when(reservationRepository.findWithDetailsById(404L)).thenReturn(Optional.empty());

        // Act & Assert: owner sees derived COMPLETED via fixed Clock
        ReservationDTO ownDto = reservationService.findOne(81L);
        assertThat(ownDto.getStatus()).isEqualTo(ReservationStatus.COMPLETED);

        // Act & Assert: missing id -> 404
        assertThatThrownBy(() -> reservationService.findOne(404L))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getStatusCode()).isEqualTo(404));

        // Act & Assert: another student -> 403 anti-IDOR
        buildUser(99L, "other", AuthoritiesConstants.STUDENT, true);
        assertThatThrownBy(() -> reservationService.findOne(81L))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(403);
                assertThat(de.getErrorKey()).isEqualTo("reservation.forbidden");
            });

        // Act & Assert: admin can view any reservation
        buildUser(1L, "admin", AuthoritiesConstants.ADMIN, true);
        assertThat(reservationService.findOne(81L).getUserLogin()).isEqualTo("student");

        // Act & Assert: findMyReservations and findAllAdmin delegate through Specification and map with Clock
        Pageable pageable = PageRequest.of(0, 10);
        when(reservationRepository.findAll(any(Specification.class), eq(pageable))).thenReturn(new PageImpl<>(List.of(pastConfirmed)));
        Page<ReservationDTO> myPage = reservationService.findMyReservations(ReservationStatus.COMPLETED, null, null, pageable);
        Page<ReservationDTO> adminPage = reservationService.findAllAdmin(1L, 3L, ReservationStatus.COMPLETED, null, null, pageable);
        assertThat(myPage.getContent()).hasSize(1);
        assertThat(myPage.getContent().get(0).getStatus()).isEqualTo(ReservationStatus.COMPLETED);
        assertThat(adminPage.getContent()).hasSize(1);

        // Act & Assert: getSpaceAvailability validates range, hides MAINTENANCE from student, allows admin
        Instant from = arTime(11, 8, 0);
        Instant to = arTime(11, 21, 0);
        assertThatThrownBy(() -> reservationService.getSpaceAvailability(1L, to, from))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getStatusCode()).isEqualTo(400));

        when(spaceRepository.findById(2L)).thenReturn(Optional.of(maint));
        when(reservationRepository.findOccupyingIntervalsForSpace(2L, Set.of(ReservationStatus.CONFIRMED), from, to)).thenReturn(List.of());

        SpaceAvailabilityDTO adminAvail = reservationService.getSpaceAvailability(2L, from, to);
        assertThat(adminAvail.getSpaceCode()).isEqualTo("LAB-M");
        assertThat(adminAvail.getOccupiedSlots()).isEmpty();

        SecurityContextHolder.getContext()
            .setAuthentication(
                new UsernamePasswordAuthenticationToken("student", "pw", List.of(new SimpleGrantedAuthority(AuthoritiesConstants.STUDENT)))
            );
        assertThatThrownBy(() -> reservationService.getSpaceAvailability(2L, from, to))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getStatusCode()).isEqualTo(404));
    }
}
