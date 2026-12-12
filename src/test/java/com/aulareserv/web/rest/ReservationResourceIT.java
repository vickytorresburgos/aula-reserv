package com.aulareserv.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.aulareserv.IntegrationTest;
import com.aulareserv.domain.Authority;
import com.aulareserv.domain.Reservation;
import com.aulareserv.domain.Space;
import com.aulareserv.domain.User;
import com.aulareserv.domain.enumeration.ReservationStatus;
import com.aulareserv.domain.enumeration.SpaceStatus;
import com.aulareserv.domain.enumeration.SpaceType;
import com.aulareserv.repository.AuthorityRepository;
import com.aulareserv.repository.ReservationRepository;
import com.aulareserv.repository.SpaceRepository;
import com.aulareserv.repository.UserRepository;
import com.aulareserv.security.AuthoritiesConstants;
import com.aulareserv.service.dto.AdminUserDTO;
import com.aulareserv.service.dto.CreateReservationRequestDTO;
import com.aulareserv.service.dto.ReservationActionReasonDTO;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/**
 * Integration tests for {@link ReservationResource} against real PostgreSQL 17.4 via Testcontainers:
 * - Creation always starts PENDING with owner from SecurityContext
 * - Consecutive semi-open intervals [startTime, endTime) allowed
 * - Competing PENDING requests allowed until approval; approval re-verifies inside TX with pessimistic lock on Space
 * - Multi-threaded concurrent approval test guaranteeing exactly 1 CONFIRMED and N-1 409 Conflict
 * - Direct PostgreSQL EXCLUDE USING gist constraint verification
 */
@AutoConfigureMockMvc
@IntegrationTest
class ReservationResourceIT {

    private static final ZoneId AR_ZONE = ZoneId.of("America/Argentina/Buenos_Aires");

    @Autowired
    private ObjectMapper om;

    @Autowired
    private SpaceRepository spaceRepository;

    @Autowired
    private ReservationRepository reservationRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AuthorityRepository authorityRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private MockMvc mockMvc;

    private LocalDate tomorrow;

    @BeforeEach
    void setUp() {
        tomorrow = LocalDate.now(AR_ZONE).plusDays(1);
    }

    private Instant tomorrowAt(int hour) {
        return ZonedDateTime.of(tomorrow.getYear(), tomorrow.getMonthValue(), tomorrow.getDayOfMonth(), hour, 0, 0, 0, AR_ZONE).toInstant();
    }

    private Space createSpace(String prefix, boolean professorOnly, boolean requiresApproval) {
        String code = (prefix + "-" + UUID.randomUUID().toString().substring(0, 6)).toUpperCase();
        return spaceRepository.saveAndFlush(
            new Space()
                .code(code)
                .name("Space " + code)
                .type(professorOnly ? SpaceType.AUDITORIUM : SpaceType.STUDY_ROOM)
                .location("Edificio Central")
                .capacity(30)
                .status(SpaceStatus.AVAILABLE)
                .professorOnly(professorOnly)
                .requiresApproval(requiresApproval)
        );
    }

    private CreateReservationRequestDTO reservationReq(Long spaceId, Instant start, Instant end, String purpose) {
        CreateReservationRequestDTO dto = new CreateReservationRequestDTO();
        dto.setSpaceId(spaceId);
        dto.setStartTime(start);
        dto.setEndTime(end);
        dto.setPurpose(purpose);
        return dto;
    }

    @Test
    @Transactional
    void consecutiveReservationsCanBothBeApprovedAndConfirmedOverlapReturns409() throws Exception {
        Space space = createSpace("CONTIG", false, false);

        // 10:00-11:00 -> 201 PENDING
        Long id1 = om
            .readTree(
                mockMvc
                    .perform(
                        post("/api/reservations")
                            .with(user("student").authorities(() -> AuthoritiesConstants.STUDENT))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(
                                om.writeValueAsBytes(reservationReq(space.getId(), tomorrowAt(10), tomorrowAt(11), "Estudio bloque 1"))
                            )
                    )
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("PENDING"))
                    .andExpect(jsonPath("$.userLogin").value("student"))
                    .andReturn()
                    .getResponse()
                    .getContentAsString()
            )
            .get("id")
            .asLong();

        // Contiguous 11:00-12:00 -> 201 PENDING
        Long id2 = om
            .readTree(
                mockMvc
                    .perform(
                        post("/api/reservations")
                            .with(user("student").authorities(() -> AuthoritiesConstants.STUDENT))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(
                                om.writeValueAsBytes(reservationReq(space.getId(), tomorrowAt(11), tomorrowAt(12), "Estudio bloque 2"))
                            )
                    )
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("PENDING"))
                    .andReturn()
                    .getResponse()
                    .getContentAsString()
            )
            .get("id")
            .asLong();

        // Admin approves both consecutive intervals [10:00, 11:00) and [11:00, 12:00) -> both 200 CONFIRMED
        mockMvc
            .perform(post("/api/reservations/{id}/approve", id1).with(user("admin").authorities(() -> AuthoritiesConstants.ADMIN)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CONFIRMED"));
        mockMvc
            .perform(post("/api/reservations/{id}/approve", id2).with(user("admin").authorities(() -> AuthoritiesConstants.ADMIN)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CONFIRMED"));

        // Availability endpoint shows both confirmed intervals without PII
        String availBody = mockMvc
            .perform(
                get("/api/reservations/availability")
                    .with(user("teacher").authorities(() -> AuthoritiesConstants.TEACHER))
                    .param("spaceId", space.getId().toString())
                    .param("from", tomorrowAt(8).toString())
                    .param("to", tomorrowAt(21).toString())
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.occupiedSlots.length()").value(2))
            .andReturn()
            .getResponse()
            .getContentAsString();
        assertThat(availBody).doesNotContain("student").doesNotContain("userLogin");

        // Overlapping 10:00-12:00 against CONFIRMED -> 409 Conflict
        mockMvc
            .perform(
                post("/api/reservations")
                    .with(user("teacher").authorities(() -> AuthoritiesConstants.TEACHER))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(om.writeValueAsBytes(reservationReq(space.getId(), tomorrowAt(10), tomorrowAt(12), "Solapamiento")))
            )
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.errorKey").value("reservation.overlap"));
    }

    @Test
    @Transactional
    void competingPendingRequestsAllowedUntilApprovalSecondOverlappingApprovalReturns409() throws Exception {
        Space auditorium = createSpace("AUD-APP", true, true);

        // Student cannot book professor_only space -> 403
        mockMvc
            .perform(
                post("/api/reservations")
                    .with(user("student").authorities(() -> AuthoritiesConstants.STUDENT))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(om.writeValueAsBytes(reservationReq(auditorium.getId(), tomorrowAt(14), tomorrowAt(16), "Intento alumno")))
            )
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.errorKey").value("space.professor.only"));

        // Teacher creates PENDING [14:00, 16:00) -> 201
        Long pending1Id = om
            .readTree(
                mockMvc
                    .perform(
                        post("/api/reservations")
                            .with(user("teacher").authorities(() -> AuthoritiesConstants.TEACHER))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(
                                om.writeValueAsBytes(
                                    reservationReq(auditorium.getId(), tomorrowAt(14), tomorrowAt(16), "Seminario docente")
                                )
                            )
                    )
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("PENDING"))
                    .andReturn()
                    .getResponse()
                    .getContentAsString()
            )
            .get("id")
            .asLong();

        // Competing PENDING [15:00, 17:00) by admin -> 201 PENDING
        Long pending2Id = om
            .readTree(
                mockMvc
                    .perform(
                        post("/api/reservations")
                            .with(user("admin").authorities(() -> AuthoritiesConstants.ADMIN))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(
                                om.writeValueAsBytes(
                                    reservationReq(auditorium.getId(), tomorrowAt(15), tomorrowAt(17), "Evento institucional")
                                )
                            )
                    )
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("PENDING"))
                    .andReturn()
                    .getResponse()
                    .getContentAsString()
            )
            .get("id")
            .asLong();

        // Teacher cannot self-approve -> 403
        mockMvc
            .perform(
                post("/api/reservations/{id}/approve", pending1Id).with(user("teacher").authorities(() -> AuthoritiesConstants.TEACHER))
            )
            .andExpect(status().isForbidden());

        // Admin approves pending1 -> 200 CONFIRMED
        mockMvc
            .perform(post("/api/reservations/{id}/approve", pending1Id).with(user("admin").authorities(() -> AuthoritiesConstants.ADMIN)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CONFIRMED"))
            .andExpect(jsonPath("$.reviewedBy").value("admin"));

        // Admin attempts to approve overlapping pending2 -> 409 Conflict
        mockMvc
            .perform(post("/api/reservations/{id}/approve", pending2Id).with(user("admin").authorities(() -> AuthoritiesConstants.ADMIN)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.errorKey").value("reservation.overlap"));

        // Admin rejects pending2 with mandatory reason -> 200 REJECTED
        mockMvc
            .perform(
                post("/api/reservations/{id}/reject", pending2Id)
                    .with(user("admin").authorities(() -> AuthoritiesConstants.ADMIN))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(om.writeValueAsBytes(new ReservationActionReasonDTO("Franja ya otorgada a seminario docente")))
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("REJECTED"))
            .andExpect(jsonPath("$.reviewedBy").value("admin"));
    }

    @Test
    @Transactional
    void antiIdorAndRoleIsolationAreEnforcedOnReservations() throws Exception {
        Space space = createSpace("IDOR", false, false);

        String json = mockMvc
            .perform(
                post("/api/reservations")
                    .with(user("teacher").authorities(() -> AuthoritiesConstants.TEACHER))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(om.writeValueAsBytes(reservationReq(space.getId(), tomorrowAt(9), tomorrowAt(10), "Consulta privada")))
            )
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
        Long teacherReservationId = om.readTree(json).get("id").asLong();

        mockMvc
            .perform(
                get("/api/reservations/{id}", teacherReservationId).with(user("student").authorities(() -> AuthoritiesConstants.STUDENT))
            )
            .andExpect(status().isForbidden());

        mockMvc
            .perform(
                post("/api/reservations/{id}/cancel", teacherReservationId).with(
                    user("student").authorities(() -> AuthoritiesConstants.STUDENT)
                )
            )
            .andExpect(status().isForbidden());

        mockMvc
            .perform(get("/api/reservations").with(user("student").authorities(() -> AuthoritiesConstants.STUDENT)))
            .andExpect(status().isForbidden());
        mockMvc
            .perform(get("/api/reservations").with(user("teacher").authorities(() -> AuthoritiesConstants.TEACHER)))
            .andExpect(status().isForbidden());
        mockMvc
            .perform(get("/api/reservations").with(user("admin").authorities(() -> AuthoritiesConstants.ADMIN)))
            .andExpect(status().isOk());

        // RN-20: Admin cannot deactivate teacher while active future reservation exists -> 409
        User teacher = userRepository.findOneWithAuthoritiesByLogin("teacher").orElseThrow();
        AdminUserDTO deactivateDto = new AdminUserDTO(teacher);
        deactivateDto.setActivated(false);
        mockMvc
            .perform(
                put("/api/admin/users")
                    .with(user("admin").authorities(() -> AuthoritiesConstants.ADMIN))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(om.writeValueAsBytes(deactivateDto))
            )
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.errorKey").value("user.has.active.future.reservations"));
    }

    @Test
    void concurrentApprovalOfOverlappingPendingRequestsGuaranteesExactlyOneConfirmedAdr04() throws Exception {
        // Non-transactional test so each concurrent approval commits in its own real PostgreSQL transaction
        Space space = createSpace("CONC-APP", false, false);
        Authority studentAuth = authorityRepository.findById(AuthoritiesConstants.STUDENT).orElseThrow();

        int threadCount = 10;
        List<User> createdUsers = new ArrayList<>();
        List<Long> pendingReservationIds = new ArrayList<>();

        for (int i = 0; i < threadCount; i++) {
            User u = new User();
            u.setLogin("conc_app_" + i + "_" + UUID.randomUUID().toString().substring(0, 5));
            u.setPassword(passwordEncoder.encode("password123"));
            u.setFirstName("Conc");
            u.setLastName("User" + i);
            u.setEmail(u.getLogin() + "@example.com");
            u.setActivated(true);
            u.setLangKey("es");
            u.setAuthorities(Set.of(studentAuth));
            User savedUser = userRepository.saveAndFlush(u);
            createdUsers.add(savedUser);

            // Create competing PENDING reservation for overlapping interval [16:00, 18:00)
            String createdBody = mockMvc
                .perform(
                    post("/api/reservations")
                        .with(user(savedUser.getLogin()).authorities(() -> AuthoritiesConstants.STUDENT))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                            om.writeValueAsBytes(
                                reservationReq(space.getId(), tomorrowAt(16), tomorrowAt(18), "Solicitud concurrente " + i)
                            )
                        )
                )
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn()
                .getResponse()
                .getContentAsString();
            pendingReservationIds.add(om.readTree(createdBody).get("id").asLong());
        }

        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch startGun = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();

        try {
            for (Long resId : pendingReservationIds) {
                futures.add(
                    executor.submit(() -> {
                        ready.countDown();
                        startGun.await(10, TimeUnit.SECONDS);
                        return mockMvc
                            .perform(
                                post("/api/reservations/{id}/approve", resId).with(
                                    user("admin").authorities(() -> AuthoritiesConstants.ADMIN)
                                )
                            )
                            .andReturn()
                            .getResponse()
                            .getStatus();
                    })
                );
            }

            assertThat(ready.await(15, TimeUnit.SECONDS)).isTrue();
            startGun.countDown();

            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : futures) {
                statuses.add(f.get(30, TimeUnit.SECONDS));
            }

            long approvedCount = statuses.stream().filter(s -> s == 200).count();
            long conflictCount = statuses.stream().filter(s -> s == 409).count();

            assertThat(approvedCount).as("Exactly 1 concurrent approval must succeed with 200 OK").isEqualTo(1);
            assertThat(conflictCount).as("All other 9 concurrent approvals must fail with 409 Conflict").isEqualTo(threadCount - 1);

            long confirmedInDb = reservationRepository.countActiveFutureBySpaceId(
                space.getId(),
                Set.of(ReservationStatus.CONFIRMED),
                Instant.now()
            );
            assertThat(confirmedInDb).isEqualTo(1L);
        } finally {
            executor.shutdownNow();
            reservationRepository.deleteAllById(pendingReservationIds);
            spaceRepository.deleteById(space.getId());
            userRepository.deleteAll(createdUsers);
        }
    }

    @Test
    @Transactional
    void postgresExclusionConstraintPhysicallyPreventsOverlappingConfirmedInsertsAdr04() {
        Space space = createSpace("GIST", false, false);
        User student = userRepository.findOneByLogin("student").orElseThrow();
        User teacher = userRepository.findOneByLogin("teacher").orElseThrow();

        // Two overlapping PENDING rows ARE allowed before approval
        reservationRepository.saveAndFlush(
            new Reservation()
                .space(space)
                .user(student)
                .startTime(tomorrowAt(10))
                .endTime(tomorrowAt(12))
                .status(ReservationStatus.PENDING)
                .purpose("Pendiente 1")
        );
        reservationRepository.saveAndFlush(
            new Reservation()
                .space(space)
                .user(teacher)
                .startTime(tomorrowAt(11))
                .endTime(tomorrowAt(13))
                .status(ReservationStatus.PENDING)
                .purpose("Pendiente 2")
        );

        // Two overlapping CONFIRMED rows MUST be physically rejected by PostgreSQL ex_reservation_no_overlap
        reservationRepository.saveAndFlush(
            new Reservation()
                .space(space)
                .user(student)
                .startTime(tomorrowAt(14))
                .endTime(tomorrowAt(16))
                .status(ReservationStatus.CONFIRMED)
                .purpose("Confirmada base")
        );

        Reservation overlappingConfirmed = new Reservation()
            .space(space)
            .user(teacher)
            .startTime(tomorrowAt(15))
            .endTime(tomorrowAt(17))
            .status(ReservationStatus.CONFIRMED)
            .purpose("Confirmada solapada ilegal");

        assertThatThrownBy(() -> reservationRepository.saveAndFlush(overlappingConfirmed)).isInstanceOf(
            DataIntegrityViolationException.class
        );
    }

    @Test
    @Transactional
    void myReservationsAdminFiltersAndCancellationLifecycleWorkEndToEnd() throws Exception {
        // Arrange
        Space space = createSpace("LIFE", false, false);

        // Student creates a reservation -> PENDING
        Long studentResId = om
            .readTree(
                mockMvc
                    .perform(
                        post("/api/reservations")
                            .with(user("student").authorities(() -> AuthoritiesConstants.STUDENT))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(
                                om.writeValueAsBytes(reservationReq(space.getId(), tomorrowAt(9), tomorrowAt(11), "Estudio matematicas"))
                            )
                    )
                    .andExpect(status().isCreated())
                    .andReturn()
                    .getResponse()
                    .getContentAsString()
            )
            .get("id")
            .asLong();

        // Teacher creates a reservation -> PENDING
        Long teacherResId = om
            .readTree(
                mockMvc
                    .perform(
                        post("/api/reservations")
                            .with(user("teacher").authorities(() -> AuthoritiesConstants.TEACHER))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(om.writeValueAsBytes(reservationReq(space.getId(), tomorrowAt(13), tomorrowAt(15), "Clase consulta")))
                    )
                    .andExpect(status().isCreated())
                    .andReturn()
                    .getResponse()
                    .getContentAsString()
            )
            .get("id")
            .asLong();

        // Act & Assert: GET /api/reservations/my returns only student's reservation with pagination header
        mockMvc
            .perform(
                get("/api/reservations/my").with(user("student").authorities(() -> AuthoritiesConstants.STUDENT)).param("status", "PENDING")
            )
            .andExpect(status().isOk())
            .andExpect(header().exists("X-Total-Count"))
            .andExpect(jsonPath("$[*].id").value(org.hamcrest.Matchers.hasItem(studentResId.intValue())))
            .andExpect(jsonPath("$[*].id").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem(teacherResId.intValue()))));

        // Act & Assert: GET /api/reservations admin filter by spaceId & status returns both
        mockMvc
            .perform(
                get("/api/reservations")
                    .with(user("admin").authorities(() -> AuthoritiesConstants.ADMIN))
                    .param("spaceId", space.getId().toString())
                    .param("status", "PENDING")
            )
            .andExpect(status().isOk())
            .andExpect(header().string("X-Total-Count", "2"));

        // Act & Assert: Admin reject without valid reason -> 400
        mockMvc
            .perform(
                post("/api/reservations/{id}/reject", studentResId)
                    .with(user("admin").authorities(() -> AuthoritiesConstants.ADMIN))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(om.writeValueAsBytes(new ReservationActionReasonDTO("corto")))
            )
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errorKey").value("reservation.review.reason.required"));

        // Act & Assert: Student cancels own reservation -> 200 CANCELLED
        mockMvc
            .perform(
                post("/api/reservations/{id}/cancel", studentResId).with(user("student").authorities(() -> AuthoritiesConstants.STUDENT))
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CANCELLED"))
            .andExpect(jsonPath("$.cancelledBy").value("student"));

        // Act & Assert: Re-cancelling terminal CANCELLED reservation -> 409 (RN-19)
        mockMvc
            .perform(
                post("/api/reservations/{id}/cancel", studentResId).with(user("student").authorities(() -> AuthoritiesConstants.STUDENT))
            )
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.errorKey").value("reservation.not.cancellable"));

        // Act & Assert: Admin cancels teacher's reservation without reason -> 400; with reason >= 10 chars -> 200 (RN-16)
        mockMvc
            .perform(
                post("/api/reservations/{id}/cancel", teacherResId)
                    .with(user("admin").authorities(() -> AuthoritiesConstants.ADMIN))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(om.writeValueAsBytes(new ReservationActionReasonDTO("no")))
            )
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errorKey").value("reservation.cancellation.reason.required"));

        mockMvc
            .perform(
                post("/api/reservations/{id}/cancel", teacherResId)
                    .with(user("admin").authorities(() -> AuthoritiesConstants.ADMIN))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(om.writeValueAsBytes(new ReservationActionReasonDTO("Mantenimiento electrico programado en el piso")))
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CANCELLED"))
            .andExpect(jsonPath("$.cancelledBy").value("admin"))
            .andExpect(jsonPath("$.cancellationReason").value("Mantenimiento electrico programado en el piso"));
    }

    @Test
    @Transactional
    void quotaUserSelfOverlapAndValidationErrorsReturnProperRfc7807Responses() throws Exception {
        // Arrange
        Space spaceA = createSpace("QUOTA-A", false, false);
        Space spaceB = createSpace("QUOTA-B", false, false);

        // Act & Assert: RFC 7807 validation errors (RN-08, RN-10) without internal stack traces
        String badGranularityBody = mockMvc
            .perform(
                post("/api/reservations")
                    .with(user("student").authorities(() -> AuthoritiesConstants.STUDENT))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        om.writeValueAsBytes(
                            reservationReq(spaceA.getId(), tomorrowAt(10).plusSeconds(1800), tomorrowAt(11).plusSeconds(1800), "Bloque 30m")
                        )
                    )
            )
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errorKey").value("reservation.time.granularity.invalid"))
            .andReturn()
            .getResponse()
            .getContentAsString();
        assertThat(badGranularityBody).doesNotContain("NullPointerException").doesNotContain("at com.aulareserv");

        // Act & Assert: Student quota = 2 active future reservations (RN-14)
        mockMvc
            .perform(
                post("/api/reservations")
                    .with(user("student").authorities(() -> AuthoritiesConstants.STUDENT))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(om.writeValueAsBytes(reservationReq(spaceA.getId(), tomorrowAt(9), tomorrowAt(10), "Reserva cuota 1")))
            )
            .andExpect(status().isCreated());
        mockMvc
            .perform(
                post("/api/reservations")
                    .with(user("student").authorities(() -> AuthoritiesConstants.STUDENT))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(om.writeValueAsBytes(reservationReq(spaceA.getId(), tomorrowAt(11), tomorrowAt(12), "Reserva cuota 2")))
            )
            .andExpect(status().isCreated());
        mockMvc
            .perform(
                post("/api/reservations")
                    .with(user("student").authorities(() -> AuthoritiesConstants.STUDENT))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        om.writeValueAsBytes(reservationReq(spaceA.getId(), tomorrowAt(14), tomorrowAt(15), "Reserva cuota 3 excedida"))
                    )
            )
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.errorKey").value("reservation.limit.exceeded"));

        // Act & Assert: User self-overlap across two different spaces (RN-14)
        Long teacherSpaceAId = om
            .readTree(
                mockMvc
                    .perform(
                        post("/api/reservations")
                            .with(user("teacher").authorities(() -> AuthoritiesConstants.TEACHER))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(
                                om.writeValueAsBytes(reservationReq(spaceA.getId(), tomorrowAt(10), tomorrowAt(12), "Clase espacio A"))
                            )
                    )
                    .andExpect(status().isCreated())
                    .andReturn()
                    .getResponse()
                    .getContentAsString()
            )
            .get("id")
            .asLong();

        mockMvc
            .perform(
                post("/api/reservations/{id}/approve", teacherSpaceAId).with(user("admin").authorities(() -> AuthoritiesConstants.ADMIN))
            )
            .andExpect(status().isOk());

        mockMvc
            .perform(
                post("/api/reservations")
                    .with(user("teacher").authorities(() -> AuthoritiesConstants.TEACHER))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(om.writeValueAsBytes(reservationReq(spaceB.getId(), tomorrowAt(11), tomorrowAt(13), "Solapamiento propio")))
            )
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.errorKey").value("reservation.user.overlap"));
    }

    @Test
    void concurrentPartialOverlapApprovalsGuaranteeZeroOverlappingConfirmedIntervalsInPostgres() throws Exception {
        // Non-transactional real PostgreSQL concurrency test over staggered overlapping intervals
        Space space = createSpace("CONC-PART", false, false);
        Authority studentAuth = authorityRepository.findById(AuthoritiesConstants.STUDENT).orElseThrow();
        int[][] intervals = { { 10, 12 }, { 11, 13 }, { 10, 11 }, { 11, 12 }, { 10, 13 }, { 11, 13 }, { 10, 12 }, { 12, 13 } };

        List<User> createdUsers = new ArrayList<>();
        List<Long> pendingIds = new ArrayList<>();

        for (int i = 0; i < intervals.length; i++) {
            User u = new User();
            u.setLogin("conc_part_" + i + "_" + UUID.randomUUID().toString().substring(0, 5));
            u.setPassword(passwordEncoder.encode("password123"));
            u.setFirstName("Conc");
            u.setLastName("Part" + i);
            u.setEmail(u.getLogin() + "@example.com");
            u.setActivated(true);
            u.setLangKey("es");
            u.setAuthorities(Set.of(studentAuth));
            User savedUser = userRepository.saveAndFlush(u);
            createdUsers.add(savedUser);

            String body = mockMvc
                .perform(
                    post("/api/reservations")
                        .with(user(savedUser.getLogin()).authorities(() -> AuthoritiesConstants.STUDENT))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                            om.writeValueAsBytes(
                                reservationReq(space.getId(), tomorrowAt(intervals[i][0]), tomorrowAt(intervals[i][1]), "Parcial " + i)
                            )
                        )
                )
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
            pendingIds.add(om.readTree(body).get("id").asLong());
        }

        ExecutorService executor = Executors.newFixedThreadPool(intervals.length);
        CountDownLatch ready = new CountDownLatch(intervals.length);
        CountDownLatch startGun = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();

        try {
            for (Long resId : pendingIds) {
                futures.add(
                    executor.submit(() -> {
                        ready.countDown();
                        startGun.await(10, TimeUnit.SECONDS);
                        return mockMvc
                            .perform(
                                post("/api/reservations/{id}/approve", resId).with(
                                    user("admin").authorities(() -> AuthoritiesConstants.ADMIN)
                                )
                            )
                            .andReturn()
                            .getResponse()
                            .getStatus();
                    })
                );
            }

            assertThat(ready.await(15, TimeUnit.SECONDS)).isTrue();
            startGun.countDown();

            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : futures) {
                statuses.add(f.get(30, TimeUnit.SECONDS));
            }

            assertThat(statuses).allSatisfy(s -> assertThat(s).isIn(200, 409));
            long approvedCount = statuses.stream().filter(s -> s == 200).count();
            assertThat(approvedCount).isGreaterThanOrEqualTo(1L);

            List<Reservation> confirmed = reservationRepository.findOccupyingIntervalsForSpace(
                space.getId(),
                Set.of(ReservationStatus.CONFIRMED),
                tomorrowAt(8),
                tomorrowAt(21)
            );
            assertThat(confirmed).hasSize((int) approvedCount);

            // Invariant: zero overlapping pairs among all CONFIRMED reservations persisted in PostgreSQL
            for (int i = 0; i < confirmed.size(); i++) {
                for (int j = i + 1; j < confirmed.size(); j++) {
                    Reservation a = confirmed.get(i);
                    Reservation b = confirmed.get(j);
                    boolean overlaps = a.getStartTime().isBefore(b.getEndTime()) && a.getEndTime().isAfter(b.getStartTime());
                    assertThat(overlaps).as("Confirmed reservations %s and %s must never overlap", a.getId(), b.getId()).isFalse();
                }
            }
        } finally {
            executor.shutdownNow();
            reservationRepository.deleteAllById(pendingIds);
            spaceRepository.deleteById(space.getId());
            userRepository.deleteAll(createdUsers);
        }
    }
}
