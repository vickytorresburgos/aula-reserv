package com.aulareserv.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.aulareserv.IntegrationTest;
import com.aulareserv.config.Constants;
import com.aulareserv.domain.Authority;
import com.aulareserv.domain.Space;
import com.aulareserv.domain.User;
import com.aulareserv.domain.enumeration.SpaceStatus;
import com.aulareserv.domain.enumeration.SpaceType;
import com.aulareserv.repository.AuthorityRepository;
import com.aulareserv.repository.SpaceRepository;
import com.aulareserv.repository.UserRepository;
import com.aulareserv.service.UserService;
import com.aulareserv.service.dto.CreateReservationRequestDTO;
import com.aulareserv.service.dto.SpaceDTO;
import com.aulareserv.web.rest.vm.ManagedUserVM;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/**
 * End-to-end Spring Security authorization, anti-IDOR, self-registration anti-escalation,
 * and CRUD restriction integration tests against real PostgreSQL.
 */
@AutoConfigureMockMvc
@IntegrationTest
@Transactional
class SecurityAuthorizationIT {

    private static final ZoneId AR_ZONE = ZoneId.of("America/Argentina/Buenos_Aires");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper om;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AuthorityRepository authorityRepository;

    @Autowired
    private UserService userService;

    @Autowired
    private SpaceRepository spaceRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private LocalDate tomorrow;

    @BeforeEach
    void setUp() {
        tomorrow = LocalDate.now(AR_ZONE).plusDays(1);
    }

    private Instant tomorrowAt(int hour) {
        return ZonedDateTime.of(tomorrow.getYear(), tomorrow.getMonthValue(), tomorrow.getDayOfMonth(), hour, 0, 0, 0, AR_ZONE).toInstant();
    }

    private Space createSpace(String prefix, boolean teacherOnly, boolean requiresApproval) {
        String code = (prefix + "-" + UUID.randomUUID().toString().substring(0, 6)).toUpperCase();
        return spaceRepository.saveAndFlush(
            new Space()
                .code(code)
                .name("Space " + code)
                .type(teacherOnly ? SpaceType.LABORATORY : SpaceType.STUDY_ROOM)
                .location("Edificio Central")
                .capacity(20)
                .status(SpaceStatus.AVAILABLE)
                .professorOnly(teacherOnly)
                .requiresApproval(requiresApproval)
        );
    }

    private User createExtraUser(String loginPrefix, String roleName) {
        Authority auth = authorityRepository.findById(roleName).orElseThrow();
        String login = loginPrefix + "_" + UUID.randomUUID().toString().substring(0, 5);
        User u = new User();
        u.setLogin(login);
        u.setPassword(passwordEncoder.encode("password123"));
        u.setFirstName("Extra");
        u.setLastName("User");
        u.setEmail(login + "@example.com");
        u.setActivated(true);
        u.setLangKey("es");
        u.setAuthorities(Set.of(auth));
        return userRepository.saveAndFlush(u);
    }

    @Test
    void unauthenticatedRequestsMustReceive401AcrossProtectedEndpoints() throws Exception {
        mockMvc.perform(get("/api/account")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/spaces")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/reservations/my")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/reservations")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/admin/users")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/users")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/authorities")).andExpect(status().isUnauthorized());
    }

    @Test
    void selfRegistrationMustNeverGrantAdminOrTeacherRoles() throws Exception {
        ManagedUserVM payload = new ManagedUserVM();
        payload.setLogin("escalator_test");
        payload.setPassword("password123");
        payload.setFirstName("Escalator");
        payload.setLastName("Attempt");
        payload.setEmail("escalator_test@example.com");
        payload.setLangKey(Constants.DEFAULT_LANGUAGE);
        payload.setAuthorities(Set.of(AuthoritiesConstants.ADMIN, AuthoritiesConstants.TEACHER));

        mockMvc
            .perform(post("/api/register").contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(payload)))
            .andExpect(status().isCreated());

        Optional<User> created = userRepository.findOneWithAuthoritiesByLogin("escalator_test");
        assertThat(created).isPresent();
        assertThat(created.orElseThrow().isActivated()).isTrue();
        assertThat(created.orElseThrow().getAuthorities()).extracting(Authority::getName).containsExactly(AuthoritiesConstants.STUDENT);

        userService.deleteUser("escalator_test");
    }

    @Test
    void legacyRoleUserMustBeRejectedWith403() throws Exception {
        mockMvc.perform(get("/api/account").with(user("legacy").authorities(() -> "ROLE_USER"))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/spaces").with(user("legacy").authorities(() -> "ROLE_USER"))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/reservations/my").with(user("legacy").authorities(() -> "ROLE_USER"))).andExpect(status().isForbidden());
    }

    @Test
    void studentAndTeacherCannotAccessAdminOrUserEnumerationEndpoints() throws Exception {
        SpaceDTO spaceDto = new SpaceDTO();
        spaceDto.setCode("SEC-01");
        spaceDto.setName("Unauthorized Space");
        spaceDto.setType(SpaceType.CLASSROOM);
        spaceDto.setLocation("P1");
        spaceDto.setCapacity(20);

        for (String role : new String[] { AuthoritiesConstants.STUDENT, AuthoritiesConstants.TEACHER }) {
            String login = role.equals(AuthoritiesConstants.STUDENT) ? "student" : "teacher";
            mockMvc.perform(get("/api/admin/users").with(user(login).authorities(() -> role))).andExpect(status().isForbidden());
            mockMvc.perform(get("/api/users").with(user(login).authorities(() -> role))).andExpect(status().isForbidden());
            mockMvc.perform(get("/api/authorities").with(user(login).authorities(() -> role))).andExpect(status().isForbidden());
            mockMvc.perform(get("/api/reservations").with(user(login).authorities(() -> role))).andExpect(status().isForbidden());
            mockMvc
                .perform(
                    post("/api/spaces")
                        .with(user(login).authorities(() -> role))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(om.writeValueAsBytes(spaceDto))
                )
                .andExpect(status().isForbidden());
        }
    }

    @Test
    void crossUserIdorAttemptsMustBeBlockedForBothStudentsAndTeachers() throws Exception {
        Space openSpace = createSpace("IDOR-OPEN", false, false);
        User student2 = createExtraUser("student2", AuthoritiesConstants.STUDENT);
        User teacher2 = createExtraUser("teacher2", AuthoritiesConstants.TEACHER);

        // Student1 creates a reservation
        CreateReservationRequestDTO req1 = new CreateReservationRequestDTO();
        req1.setSpaceId(openSpace.getId());
        req1.setStartTime(tomorrowAt(9));
        req1.setEndTime(tomorrowAt(10));
        req1.setPurpose("Reserva de student 1");

        Long studentResId = om
            .readTree(
                mockMvc
                    .perform(
                        post("/api/reservations")
                            .with(user("student").authorities(() -> AuthoritiesConstants.STUDENT))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(om.writeValueAsBytes(req1))
                    )
                    .andExpect(status().isCreated())
                    .andReturn()
                    .getResponse()
                    .getContentAsString()
            )
            .get("id")
            .asLong();

        // Teacher1 creates a reservation
        CreateReservationRequestDTO req2 = new CreateReservationRequestDTO();
        req2.setSpaceId(openSpace.getId());
        req2.setStartTime(tomorrowAt(11));
        req2.setEndTime(tomorrowAt(12));
        req2.setPurpose("Reserva de teacher 1");

        Long teacherResId = om
            .readTree(
                mockMvc
                    .perform(
                        post("/api/reservations")
                            .with(user("teacher").authorities(() -> AuthoritiesConstants.TEACHER))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(om.writeValueAsBytes(req2))
                    )
                    .andExpect(status().isCreated())
                    .andReturn()
                    .getResponse()
                    .getContentAsString()
            )
            .get("id")
            .asLong();

        // Student2 cannot view or cancel Student1's reservation -> 403
        mockMvc
            .perform(
                get("/api/reservations/{id}", studentResId).with(user(student2.getLogin()).authorities(() -> AuthoritiesConstants.STUDENT))
            )
            .andExpect(status().isForbidden());
        mockMvc
            .perform(
                post("/api/reservations/{id}/cancel", studentResId).with(
                    user(student2.getLogin()).authorities(() -> AuthoritiesConstants.STUDENT)
                )
            )
            .andExpect(status().isForbidden());

        // Teacher2 cannot view or cancel Teacher1's OR Student1's reservation -> 403
        mockMvc
            .perform(
                get("/api/reservations/{id}", teacherResId).with(user(teacher2.getLogin()).authorities(() -> AuthoritiesConstants.TEACHER))
            )
            .andExpect(status().isForbidden());
        mockMvc
            .perform(
                post("/api/reservations/{id}/cancel", teacherResId).with(
                    user(teacher2.getLogin()).authorities(() -> AuthoritiesConstants.TEACHER)
                )
            )
            .andExpect(status().isForbidden());
        mockMvc
            .perform(
                post("/api/reservations/{id}/cancel", studentResId).with(
                    user(teacher2.getLogin()).authorities(() -> AuthoritiesConstants.TEACHER)
                )
            )
            .andExpect(status().isForbidden());

        // Owners CAN view and cancel their own reservations -> 200
        mockMvc
            .perform(get("/api/reservations/{id}", studentResId).with(user("student").authorities(() -> AuthoritiesConstants.STUDENT)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.userLogin").value("student"));
        mockMvc
            .perform(
                post("/api/reservations/{id}/cancel", teacherResId).with(user("teacher").authorities(() -> AuthoritiesConstants.TEACHER))
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    void forgedIdentityStatusAuditFieldsAndUnsafeCrudMethodsMustBeRejectedOrIgnored() throws Exception {
        Space approvalSpace = createSpace("FORGE", false, true);

        // Client attempts to spoof userId, userLogin, status=CONFIRMED, reviewedBy, createdBy
        String forgedJson =
            "{" +
            "\"spaceId\":" +
            approvalSpace.getId() +
            "," +
            "\"startTime\":\"" +
            tomorrowAt(14) +
            "\"," +
            "\"endTime\":\"" +
            tomorrowAt(15) +
            "\"," +
            "\"purpose\":\"Intento de falsificar identidad y estado\"," +
            "\"userId\":1," +
            "\"userLogin\":\"admin\"," +
            "\"status\":\"CONFIRMED\"," +
            "\"reviewedBy\":\"admin\"," +
            "\"createdBy\":\"admin\"" +
            "}";

        String responseBody = mockMvc
            .perform(
                post("/api/reservations")
                    .with(user("student").authorities(() -> AuthoritiesConstants.STUDENT))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(forgedJson)
            )
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.userLogin").value("student"))
            .andExpect(jsonPath("$.status").value("PENDING"))
            .andExpect(jsonPath("$.reviewedBy").doesNotExist())
            .andReturn()
            .getResponse()
            .getContentAsString();

        Long resId = om.readTree(responseBody).get("id").asLong();

        // Unsafe generic CRUD endpoints on /api/reservations/{id} must NOT be available (405)
        mockMvc
            .perform(
                put("/api/reservations/{id}", resId)
                    .with(user("student").authorities(() -> AuthoritiesConstants.STUDENT))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(forgedJson)
            )
            .andExpect(status().isMethodNotAllowed());
        mockMvc
            .perform(
                patch("/api/reservations/{id}", resId)
                    .with(user("student").authorities(() -> AuthoritiesConstants.STUDENT))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"status\":\"CONFIRMED\"}")
            )
            .andExpect(status().isMethodNotAllowed());
        mockMvc
            .perform(delete("/api/reservations/{id}", resId).with(user("student").authorities(() -> AuthoritiesConstants.STUDENT)))
            .andExpect(status().isMethodNotAllowed());
    }
}
