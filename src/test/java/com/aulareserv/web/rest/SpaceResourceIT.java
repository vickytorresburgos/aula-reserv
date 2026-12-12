package com.aulareserv.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.aulareserv.IntegrationTest;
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
import com.aulareserv.service.dto.SpaceDTO;
import com.aulareserv.service.dto.SpaceStatusUpdateDTO;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/**
 * Integration tests for {@link SpaceResource} against real PostgreSQL via Testcontainers.
 */
@AutoConfigureMockMvc
@IntegrationTest
class SpaceResourceIT {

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
    private MockMvc mockMvc;

    private LocalDate tomorrow;

    @BeforeEach
    void setUp() {
        tomorrow = LocalDate.now(AR_ZONE).plusDays(1);
    }

    private Instant tomorrowAt(int hour) {
        return ZonedDateTime.of(tomorrow.getYear(), tomorrow.getMonthValue(), tomorrow.getDayOfMonth(), hour, 0, 0, 0, AR_ZONE).toInstant();
    }

    private SpaceDTO sampleSpaceDto(String code) {
        SpaceDTO dto = new SpaceDTO();
        dto.setCode(code);
        dto.setName("Sala " + code);
        dto.setType(SpaceType.STUDY_ROOM);
        dto.setLocation("Edificio Norte - Piso 2");
        dto.setCapacity(25);
        dto.setStatus(SpaceStatus.AVAILABLE);
        dto.setProfessorOnly(false);
        dto.setRequiresApproval(false);
        return dto;
    }

    @Test
    void unauthenticatedUserGets401OnSpaces() throws Exception {
        mockMvc.perform(get("/api/spaces")).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = "student", authorities = AuthoritiesConstants.STUDENT)
    void studentCannotCreateSpace() throws Exception {
        mockMvc
            .perform(post("/api/spaces").contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(sampleSpaceDto("FORB-01"))))
            .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "teacher", authorities = AuthoritiesConstants.TEACHER)
    void professorCannotCreateSpace() throws Exception {
        mockMvc
            .perform(post("/api/spaces").contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(sampleSpaceDto("FORB-02"))))
            .andExpect(status().isForbidden());
    }

    @Test
    @Transactional
    @WithMockUser(username = "admin", authorities = AuthoritiesConstants.ADMIN)
    void adminCreatesSpaceNormalizesCodeAndRejectsDuplicateRn01() throws Exception {
        mockMvc
            .perform(
                post("/api/spaces").contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(sampleSpaceDto("aula-it-01")))
            )
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.code").value("AULA-IT-01"))
            .andExpect(jsonPath("$.status").value("AVAILABLE"));

        mockMvc
            .perform(
                post("/api/spaces").contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(sampleSpaceDto("AULA-IT-01")))
            )
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.errorKey").value("space.code.exists"));
    }

    @Test
    @Transactional
    @WithMockUser(username = "student", authorities = AuthoritiesConstants.STUDENT)
    void studentSeesOnlyAvailableSpacesAndAvailabilityHasNoPii() throws Exception {
        Space avail = spaceRepository.saveAndFlush(
            new Space()
                .code("AVAIL-IT-1")
                .name("Sala Disponible")
                .type(SpaceType.STUDY_ROOM)
                .location("Piso 1")
                .capacity(10)
                .status(SpaceStatus.AVAILABLE)
                .professorOnly(false)
                .requiresApproval(false)
        );
        spaceRepository.saveAndFlush(
            new Space()
                .code("MAINT-IT-1")
                .name("Sala Mantenimiento")
                .type(SpaceType.STUDY_ROOM)
                .location("Piso 1")
                .capacity(10)
                .status(SpaceStatus.MAINTENANCE)
                .professorOnly(false)
                .requiresApproval(false)
        );

        User student = userRepository.findOneByLogin("student").orElseThrow();
        reservationRepository.saveAndFlush(
            new Reservation()
                .space(avail)
                .user(student)
                .startTime(tomorrowAt(10))
                .endTime(tomorrowAt(12))
                .status(ReservationStatus.CONFIRMED)
                .purpose("Grupo de estudio privado")
        );

        // Listing as student hides MAINTENANCE space
        mockMvc
            .perform(get("/api/spaces"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.[*].code").value(hasItem("AVAIL-IT-1")))
            .andExpect(jsonPath("$.[*].code").value(not(hasItem("MAINT-IT-1"))));

        // Filtering by overlapping availability range excludes AVAIL-IT-1
        mockMvc
            .perform(get("/api/spaces").param("availableFrom", tomorrowAt(11).toString()).param("availableTo", tomorrowAt(13).toString()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.[*].code").value(not(hasItem("AVAIL-IT-1"))));

        // Availability endpoint returns occupied slot without exposing any user PII
        String body = mockMvc
            .perform(
                get("/api/spaces/{id}/availability", avail.getId())
                    .param("from", tomorrowAt(8).toString())
                    .param("to", tomorrowAt(21).toString())
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.spaceCode").value("AVAIL-IT-1"))
            .andExpect(jsonPath("$.occupiedSlots[0].status").value("CONFIRMED"))
            .andReturn()
            .getResponse()
            .getContentAsString();

        assertThat(body).doesNotContain("student@localhost").doesNotContain("userLogin").doesNotContain("userId");
    }

    @Test
    @Transactional
    @WithMockUser(username = "admin", authorities = AuthoritiesConstants.ADMIN)
    void adminCannotDeleteOrDisableSpaceWithActiveFutureReservationsRn04Rn05() throws Exception {
        Space space = spaceRepository.saveAndFlush(
            new Space()
                .code("LOCK-IT-01")
                .name("Auditorio Lock")
                .type(SpaceType.AUDITORIUM)
                .location("PB")
                .capacity(100)
                .status(SpaceStatus.AVAILABLE)
                .professorOnly(true)
                .requiresApproval(true)
        );
        User professor = userRepository.findOneByLogin("teacher").orElseThrow();
        reservationRepository.saveAndFlush(
            new Reservation()
                .space(space)
                .user(professor)
                .startTime(tomorrowAt(14))
                .endTime(tomorrowAt(16))
                .status(ReservationStatus.PENDING)
                .purpose("Jornada docente futura")
        );

        // RN-04: cannot delete physically
        mockMvc
            .perform(delete("/api/spaces/{id}", space.getId()))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.errorKey").value("space.has.reservations"));

        // RN-05: cannot move to MAINTENANCE while active future reservation exists
        SpaceStatusUpdateDTO statusUpdate = new SpaceStatusUpdateDTO();
        statusUpdate.setStatus(SpaceStatus.MAINTENANCE);
        mockMvc
            .perform(
                patch("/api/spaces/{id}/status", space.getId())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(om.writeValueAsBytes(statusUpdate))
            )
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.errorKey").value("space.has.active.future.reservations"));
    }

    @Test
    @Transactional
    void adminCrudFiltersStatusVisibilityAndDeleteWithoutHistoryWorkAgainstPostgres() throws Exception {
        // Arrange: admin creates two spaces
        SpaceDTO s1Dto = sampleSpaceDto("filt-lab-1");
        s1Dto.setType(SpaceType.LABORATORY);
        s1Dto.setCapacity(35);
        s1Dto.setLocation("Pabellon Sur");
        s1Dto.setProfessorOnly(true);

        Long space1Id = om
            .readTree(
                mockMvc
                    .perform(
                        post("/api/spaces")
                            .with(user("admin").authorities(() -> AuthoritiesConstants.ADMIN))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(om.writeValueAsBytes(s1Dto))
                    )
                    .andExpect(status().isCreated())
                    .andReturn()
                    .getResponse()
                    .getContentAsString()
            )
            .get("id")
            .asLong();

        SpaceDTO s2Dto = sampleSpaceDto("filt-aula-2");
        s2Dto.setType(SpaceType.CLASSROOM);
        s2Dto.setCapacity(15);
        s2Dto.setLocation("Edificio Norte");

        mockMvc
            .perform(
                post("/api/spaces")
                    .with(user("admin").authorities(() -> AuthoritiesConstants.ADMIN))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(om.writeValueAsBytes(s2Dto))
            )
            .andExpect(status().isCreated());

        // Act & Assert: filters (type, minCapacity, location, search)
        mockMvc
            .perform(
                get("/api/spaces")
                    .with(user("teacher").authorities(() -> AuthoritiesConstants.TEACHER))
                    .param("type", "LABORATORY")
                    .param("minCapacity", "30")
                    .param("location", "sur")
                    .param("search", "FILT-LAB")
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.[*].code").value(hasItem("FILT-LAB-1")))
            .andExpect(jsonPath("$.[*].code").value(not(hasItem("FILT-AULA-2"))));

        // Act & Assert: non-admin cannot PUT, PATCH status, or DELETE -> 403
        s1Dto.setCapacity(50);
        mockMvc
            .perform(
                put("/api/spaces/{id}", space1Id)
                    .with(user("teacher").authorities(() -> AuthoritiesConstants.TEACHER))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(om.writeValueAsBytes(s1Dto))
            )
            .andExpect(status().isForbidden());
        mockMvc
            .perform(
                patch("/api/spaces/{id}/status", space1Id)
                    .with(user("student").authorities(() -> AuthoritiesConstants.STUDENT))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(om.writeValueAsBytes(new SpaceStatusUpdateDTO()))
            )
            .andExpect(status().isForbidden());
        mockMvc
            .perform(delete("/api/spaces/{id}", space1Id).with(user("student").authorities(() -> AuthoritiesConstants.STUDENT)))
            .andExpect(status().isForbidden());

        // Act & Assert: Admin updates space via PUT and rejects duplicate code with 409
        mockMvc
            .perform(
                put("/api/spaces/{id}", space1Id)
                    .with(user("admin").authorities(() -> AuthoritiesConstants.ADMIN))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(om.writeValueAsBytes(s1Dto))
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.capacity").value(50));

        s1Dto.setCode("FILT-AULA-2");
        mockMvc
            .perform(
                put("/api/spaces/{id}", space1Id)
                    .with(user("admin").authorities(() -> AuthoritiesConstants.ADMIN))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(om.writeValueAsBytes(s1Dto))
            )
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.errorKey").value("space.code.exists"));

        // Act & Assert: Admin sets INACTIVE (no future reservations); student gets 404 on GET /{id}, admin gets 200
        SpaceStatusUpdateDTO toInactive = new SpaceStatusUpdateDTO();
        toInactive.setStatus(SpaceStatus.INACTIVE);
        mockMvc
            .perform(
                patch("/api/spaces/{id}/status", space1Id)
                    .with(user("admin").authorities(() -> AuthoritiesConstants.ADMIN))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(om.writeValueAsBytes(toInactive))
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("INACTIVE"));

        mockMvc
            .perform(get("/api/spaces/{id}", space1Id).with(user("student").authorities(() -> AuthoritiesConstants.STUDENT)))
            .andExpect(status().isNotFound());
        mockMvc
            .perform(get("/api/spaces/{id}", space1Id).with(user("admin").authorities(() -> AuthoritiesConstants.ADMIN)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("INACTIVE"));

        // Act & Assert: Admin physically deletes space with no reservation history -> 204
        mockMvc
            .perform(delete("/api/spaces/{id}", space1Id).with(user("admin").authorities(() -> AuthoritiesConstants.ADMIN)))
            .andExpect(status().isNoContent());
        assertThat(spaceRepository.findById(space1Id)).isEmpty();
    }
}
