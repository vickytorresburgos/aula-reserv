package com.aulareserv.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.aulareserv.domain.Reservation;
import com.aulareserv.domain.Space;
import com.aulareserv.domain.enumeration.ReservationStatus;
import com.aulareserv.domain.enumeration.SpaceStatus;
import com.aulareserv.domain.enumeration.SpaceType;
import com.aulareserv.repository.ReservationRepository;
import com.aulareserv.repository.SpaceRepository;
import com.aulareserv.security.AuthoritiesConstants;
import com.aulareserv.service.dto.SpaceAvailabilityDTO;
import com.aulareserv.service.dto.SpaceDTO;
import com.aulareserv.service.error.DomainException;
import com.aulareserv.service.mapper.SpaceMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

@ExtendWith(MockitoExtension.class)
class SpaceServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-10T12:00:00Z");

    @Mock
    private SpaceRepository spaceRepository;

    @Mock
    private ReservationRepository reservationRepository;

    private SpaceService spaceService;

    @BeforeEach
    void setUp() {
        spaceService = new SpaceService(
            spaceRepository,
            reservationRepository,
            Mappers.getMapper(SpaceMapper.class),
            Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void mockUserRole(String role) {
        SecurityContextHolder.getContext()
            .setAuthentication(new UsernamePasswordAuthenticationToken("actor", "pass", List.of(new SimpleGrantedAuthority(role))));
    }

    private SpaceDTO validSpaceDto() {
        SpaceDTO dto = new SpaceDTO();
        dto.setCode(" aula-101 ");
        dto.setName("Aula 101");
        dto.setType(SpaceType.CLASSROOM);
        dto.setLocation("Edificio Central - Piso 1");
        dto.setCapacity(40);
        dto.setStatus(SpaceStatus.AVAILABLE);
        dto.setProfessorOnly(false);
        dto.setRequiresApproval(false);
        return dto;
    }

    @Test
    void createShouldNormalizeCodeToUppercaseAndSave() {
        when(spaceRepository.existsByCodeIgnoreCase("AULA-101")).thenReturn(false);
        when(spaceRepository.save(any(Space.class))).thenAnswer(inv -> {
            Space s = inv.getArgument(0);
            s.setId(1L);
            return s;
        });

        SpaceDTO result = spaceService.create(validSpaceDto());

        assertThat(result.getId()).isEqualTo(1L);
        assertThat(result.getCode()).isEqualTo("AULA-101");
        assertThat(result.getStatus()).isEqualTo(SpaceStatus.AVAILABLE);
    }

    @Test
    void createShouldRejectDuplicateCodeWithConflictRn01() {
        when(spaceRepository.existsByCodeIgnoreCase("AULA-101")).thenReturn(true);

        assertThatThrownBy(() -> spaceService.create(validSpaceDto()))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(409);
                assertThat(de.getErrorKey()).isEqualTo("space.code.exists");
            });
    }

    @Test
    void createShouldRejectInvalidCapacityRn02() {
        SpaceDTO dto = validSpaceDto();
        dto.setCapacity(0);
        when(spaceRepository.existsByCodeIgnoreCase("AULA-101")).thenReturn(false);

        assertThatThrownBy(() -> spaceService.create(dto))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getStatusCode()).isEqualTo(400));
    }

    @Test
    void deleteShouldRejectSpaceWithReservationHistoryRn04() {
        Space space = new Space().id(10L).code("LAB-01").status(SpaceStatus.AVAILABLE);
        when(spaceRepository.findById(10L)).thenReturn(Optional.of(space));
        when(reservationRepository.existsBySpaceId(10L)).thenReturn(true);

        assertThatThrownBy(() -> spaceService.delete(10L))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(409);
                assertThat(de.getErrorKey()).isEqualTo("space.has.reservations");
            });
        verify(spaceRepository, never()).delete(any(Space.class));
    }

    @Test
    void deleteShouldSucceedWhenSpaceHasNoReservationsRn04() {
        Space space = new Space().id(10L).code("LAB-01").status(SpaceStatus.AVAILABLE);
        when(spaceRepository.findById(10L)).thenReturn(Optional.of(space));
        when(reservationRepository.existsBySpaceId(10L)).thenReturn(false);

        spaceService.delete(10L);

        verify(spaceRepository).delete(space);
    }

    @Test
    void updateStatusShouldRejectMaintenanceWhenActiveFutureReservationsExistRn05() {
        Space space = new Space().id(10L).code("AUD-01").status(SpaceStatus.AVAILABLE);
        when(spaceRepository.findById(10L)).thenReturn(Optional.of(space));
        when(reservationRepository.countActiveFutureBySpaceId(eq(10L), any(), eq(FIXED_NOW))).thenReturn(2L);

        assertThatThrownBy(() -> spaceService.updateStatus(10L, SpaceStatus.MAINTENANCE))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(409);
                assertThat(de.getErrorKey()).isEqualTo("space.has.active.future.reservations");
            });
    }

    @Test
    void updateStatusShouldSucceedWhenNoActiveFutureReservationsRn05() {
        Space space = new Space().id(10L).code("AUD-01").status(SpaceStatus.AVAILABLE);
        when(spaceRepository.findById(10L)).thenReturn(Optional.of(space));
        when(reservationRepository.countActiveFutureBySpaceId(eq(10L), any(), eq(FIXED_NOW))).thenReturn(0L);
        when(spaceRepository.save(space)).thenReturn(space);

        SpaceDTO updated = spaceService.updateStatus(10L, SpaceStatus.INACTIVE);

        assertThat(updated.getStatus()).isEqualTo(SpaceStatus.INACTIVE);
    }

    @Test
    void findOneShouldHideMaintenanceSpaceFromStudentRn03() {
        mockUserRole(AuthoritiesConstants.STUDENT);
        Space space = new Space().id(5L).code("LAB-02").status(SpaceStatus.MAINTENANCE);
        when(spaceRepository.findById(5L)).thenReturn(Optional.of(space));

        assertThatThrownBy(() -> spaceService.findOne(5L))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getStatusCode()).isEqualTo(404));
    }

    @Test
    void findOneShouldAllowAdminToViewMaintenanceSpaceRn03() {
        mockUserRole(AuthoritiesConstants.ADMIN);
        Space space = new Space().id(5L).code("LAB-02").name("Lab 2").status(SpaceStatus.MAINTENANCE);
        when(spaceRepository.findById(5L)).thenReturn(Optional.of(space));

        SpaceDTO dto = spaceService.findOne(5L);

        assertThat(dto.getCode()).isEqualTo("LAB-02");
        assertThat(dto.getStatus()).isEqualTo(SpaceStatus.MAINTENANCE);
    }

    @Test
    void getAvailabilityShouldReturnOccupiedSlotsWithoutPiiAndValidateRange() {
        mockUserRole(AuthoritiesConstants.STUDENT);
        Space space = new Space().id(7L).code("SALA-01").name("Sala 1").status(SpaceStatus.AVAILABLE);
        Instant from = Instant.parse("2026-12-11T11:00:00Z");
        Instant to = Instant.parse("2026-12-12T00:00:00Z");
        Reservation r1 = new Reservation()
            .id(100L)
            .startTime(Instant.parse("2026-12-11T13:00:00Z"))
            .endTime(Instant.parse("2026-12-11T15:00:00Z"))
            .status(ReservationStatus.CONFIRMED);

        when(spaceRepository.findById(7L)).thenReturn(Optional.of(space));
        when(reservationRepository.findOccupyingIntervalsForSpace(eq(7L), any(), eq(from), eq(to))).thenReturn(List.of(r1));

        SpaceAvailabilityDTO result = spaceService.getAvailability(7L, from, to);

        assertThat(result.getSpaceCode()).isEqualTo("SALA-01");
        assertThat(result.getOccupiedSlots()).hasSize(1);
        assertThat(result.getOccupiedSlots().get(0).getStatus()).isEqualTo(ReservationStatus.CONFIRMED);

        assertThatThrownBy(() -> spaceService.getAvailability(7L, to, from))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getStatusCode()).isEqualTo(400));
    }

    @Test
    void createShouldValidateRequiredAttributesAndDefaultStatusToAvailableRn02() {
        // Arrange & Act & Assert: blank code
        SpaceDTO blankCode = validSpaceDto();
        blankCode.setCode("   ");
        assertThatThrownBy(() -> spaceService.create(blankCode))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getErrorKey()).isEqualTo("space.code.required"));

        // Arrange & Act & Assert: blank name, null type, blank location
        when(spaceRepository.existsByCodeIgnoreCase("AULA-101")).thenReturn(false);

        SpaceDTO blankName = validSpaceDto();
        blankName.setName(" ");
        assertThatThrownBy(() -> spaceService.create(blankName))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getErrorKey()).isEqualTo("space.name.required"));

        SpaceDTO nullType = validSpaceDto();
        nullType.setType(null);
        assertThatThrownBy(() -> spaceService.create(nullType))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getErrorKey()).isEqualTo("space.type.required"));

        SpaceDTO blankLoc = validSpaceDto();
        blankLoc.setLocation("");
        assertThatThrownBy(() -> spaceService.create(blankLoc))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getErrorKey()).isEqualTo("space.location.required"));

        // Arrange & Act: null status defaults to AVAILABLE and trims description
        SpaceDTO defaultStatusDto = validSpaceDto();
        defaultStatusDto.setStatus(null);
        defaultStatusDto.setDescription("  Proyector HDMI  ");
        when(spaceRepository.save(any(Space.class))).thenAnswer(inv -> inv.getArgument(0));

        SpaceDTO created = spaceService.create(defaultStatusDto);

        // Assert
        assertThat(created.getStatus()).isEqualTo(SpaceStatus.AVAILABLE);
        assertThat(created.getDescription()).isEqualTo("Proyector HDMI");
    }

    @Test
    void updateShouldNormalizeCodeCheckDuplicatesAndProtectActiveFutureReservationsRn01Rn05() {
        // Arrange
        Space existing = new Space()
            .id(10L)
            .code("AULA-101")
            .name("Aula 101")
            .type(SpaceType.CLASSROOM)
            .location("Piso 1")
            .capacity(30)
            .status(SpaceStatus.AVAILABLE)
            .professorOnly(false)
            .requiresApproval(false);
        when(spaceRepository.findById(404L)).thenReturn(Optional.empty());
        when(spaceRepository.findById(10L)).thenReturn(Optional.of(existing));

        // Act & Assert: missing space -> 404
        assertThatThrownBy(() -> spaceService.update(404L, validSpaceDto()))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getStatusCode()).isEqualTo(404));

        // Act & Assert: duplicate code on another space -> 409
        SpaceDTO duplicateDto = validSpaceDto();
        duplicateDto.setCode("aula-202");
        when(spaceRepository.existsByCodeIgnoreCaseAndIdNot("AULA-202", 10L)).thenReturn(true);
        assertThatThrownBy(() -> spaceService.update(10L, duplicateDto))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(409);
                assertThat(de.getErrorKey()).isEqualTo("space.code.exists");
            });

        // Act & Assert: transitioning to INACTIVE with active future reservations -> 409 (RN-05)
        SpaceDTO disableDto = validSpaceDto();
        disableDto.setStatus(SpaceStatus.INACTIVE);
        when(spaceRepository.existsByCodeIgnoreCaseAndIdNot("AULA-101", 10L)).thenReturn(false);
        when(reservationRepository.countActiveFutureBySpaceId(eq(10L), any(), eq(FIXED_NOW))).thenReturn(1L);
        assertThatThrownBy(() -> spaceService.update(10L, disableDto))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(409);
                assertThat(de.getErrorKey()).isEqualTo("space.has.active.future.reservations");
            });

        // Act & Assert: valid update when no active future reservations
        when(reservationRepository.countActiveFutureBySpaceId(eq(10L), any(), eq(FIXED_NOW))).thenReturn(0L);
        when(spaceRepository.save(existing)).thenReturn(existing);
        disableDto.setCapacity(45);
        disableDto.setProfessorOnly(true);
        SpaceDTO updated = spaceService.update(10L, disableDto);
        assertThat(updated.getCapacity()).isEqualTo(45);
        assertThat(updated.getStatus()).isEqualTo(SpaceStatus.INACTIVE);
        assertThat(updated.getProfessorOnly()).isTrue();
    }

    @Test
    @SuppressWarnings("unchecked")
    void updateStatusDeleteFindAllAndGetAvailabilityShouldHandleEdgeBranches() {
        // Arrange & Act & Assert: null status -> 400; missing space -> 404
        assertThatThrownBy(() -> spaceService.updateStatus(10L, null))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getStatusCode()).isEqualTo(400));

        when(spaceRepository.findById(404L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> spaceService.delete(404L))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getStatusCode()).isEqualTo(404));

        // Re-enabling MAINTENANCE -> AVAILABLE skips active reservation check
        Space maint = new Space().id(12L).code("LAB-12").name("Lab 12").status(SpaceStatus.MAINTENANCE);
        when(spaceRepository.findById(12L)).thenReturn(Optional.of(maint));
        when(spaceRepository.save(maint)).thenReturn(maint);
        SpaceDTO reenabled = spaceService.updateStatus(12L, SpaceStatus.AVAILABLE);
        assertThat(reenabled.getStatus()).isEqualTo(SpaceStatus.AVAILABLE);
        verify(reservationRepository, never()).countActiveFutureBySpaceId(eq(12L), any(), any());

        // findAll validates incomplete or inverted availability range
        Pageable pageable = PageRequest.of(0, 10);
        Instant t1 = Instant.parse("2026-12-11T13:00:00Z");
        Instant t2 = Instant.parse("2026-12-11T15:00:00Z");
        assertThatThrownBy(() -> spaceService.findAll(null, null, null, null, null, t1, null, pageable))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getErrorKey()).isEqualTo("space.availability.range.incomplete"));
        assertThatThrownBy(() -> spaceService.findAll(null, null, null, null, null, t2, t1, pageable))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getErrorKey()).isEqualTo("space.availability.range.invalid"));

        mockUserRole(AuthoritiesConstants.STUDENT);
        when(spaceRepository.findAll(any(Specification.class), eq(pageable))).thenReturn(new PageImpl<>(List.of(maint)));
        Page<SpaceDTO> page = spaceService.findAll(SpaceType.LABORATORY, 10, "Piso", "LAB", SpaceStatus.INACTIVE, t1, t2, pageable);
        assertThat(page.getContent()).hasSize(1);

        // getAvailability hides MAINTENANCE space from student (404)
        maint.setStatus(SpaceStatus.MAINTENANCE);
        assertThatThrownBy(() -> spaceService.getAvailability(12L, t1, t2))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> assertThat(((DomainException) ex).getStatusCode()).isEqualTo(404));
    }
}
