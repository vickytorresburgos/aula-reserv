package com.aulareserv.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.aulareserv.domain.Authority;
import com.aulareserv.domain.User;
import com.aulareserv.domain.enumeration.ReservationStatus;
import com.aulareserv.repository.AuthorityRepository;
import com.aulareserv.repository.ReservationRepository;
import com.aulareserv.repository.UserRepository;
import com.aulareserv.security.AuthoritiesConstants;
import com.aulareserv.service.dto.AdminUserDTO;
import com.aulareserv.service.error.DomainException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Pure unit tests for AulaReserv business rules in {@link UserService} (RN-20, RN-22).
 */
@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-10T13:00:00Z");

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private AuthorityRepository authorityRepository;

    @Mock
    private ReservationRepository reservationRepository;

    private UserService userService;

    @BeforeEach
    void setUp() {
        userService = new UserService(
            userRepository,
            passwordEncoder,
            authorityRepository,
            reservationRepository,
            Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void registerUserShouldIgnoreRequestedPrivilegedRolesAndForceActiveStudentRn22() {
        // Arrange
        AdminUserDTO registrationDto = new AdminUserDTO();
        registrationDto.setLogin("NewStudent");
        registrationDto.setEmail("NEW@EXAMPLE.COM");
        registrationDto.setFirstName("Ana");
        registrationDto.setLastName("Perez");
        registrationDto.setLangKey("es");
        registrationDto.setAuthorities(Set.of(AuthoritiesConstants.ADMIN, AuthoritiesConstants.TEACHER));

        Authority studentAuth = new Authority();
        studentAuth.setName(AuthoritiesConstants.STUDENT);

        when(userRepository.findOneByLogin("newstudent")).thenReturn(Optional.empty());
        when(userRepository.findOneByEmailIgnoreCase("NEW@EXAMPLE.COM")).thenReturn(Optional.empty());
        when(passwordEncoder.encode("secret123")).thenReturn("hashed-pw");
        when(authorityRepository.findById(AuthoritiesConstants.STUDENT)).thenReturn(Optional.of(studentAuth));

        // Act
        User registered = userService.registerUser(registrationDto, "secret123");

        // Assert
        assertThat(registered.getLogin()).isEqualTo("newstudent");
        assertThat(registered.getEmail()).isEqualTo("new@example.com");
        assertThat(registered.isActivated()).isTrue();
        assertThat(registered.getAuthorities()).extracting(Authority::getName).containsExactly(AuthoritiesConstants.STUDENT);
        verify(authorityRepository, never()).findById(AuthoritiesConstants.ADMIN);
        verify(authorityRepository, never()).findById(AuthoritiesConstants.TEACHER);
        verify(userRepository).save(registered);
    }

    @Test
    void updateUserShouldBlockDeactivationWhenActiveFutureReservationsExistRn20() {
        // Arrange
        Authority studentAuth = new Authority();
        studentAuth.setName(AuthoritiesConstants.STUDENT);
        User existing = new User();
        existing.setId(3L);
        existing.setLogin("student");
        existing.setEmail("student@localhost");
        existing.setActivated(true);
        existing.setAuthorities(new HashSet<>(Set.of(studentAuth)));

        AdminUserDTO updateDto = new AdminUserDTO(existing);
        updateDto.setActivated(false);

        when(userRepository.findById(3L)).thenReturn(Optional.of(existing));
        when(
            reservationRepository.countActiveFutureByUserId(
                eq(3L),
                eq(Set.of(ReservationStatus.CONFIRMED, ReservationStatus.PENDING)),
                eq(FIXED_NOW)
            )
        ).thenReturn(2L);

        // Act & Assert
        assertThatThrownBy(() -> userService.updateUser(updateDto))
            .isInstanceOf(DomainException.class)
            .satisfies(ex -> {
                DomainException de = (DomainException) ex;
                assertThat(de.getStatusCode()).isEqualTo(409);
                assertThat(de.getErrorKey()).isEqualTo("user.has.active.future.reservations");
            });
        assertThat(existing.isActivated()).isTrue();
    }

    @Test
    void updateUserShouldAllowDeactivationWhenNoActiveFutureReservationsExistRn20() {
        // Arrange
        Authority studentAuth = new Authority();
        studentAuth.setName(AuthoritiesConstants.STUDENT);
        User existing = new User();
        existing.setId(3L);
        existing.setLogin("student");
        existing.setEmail("student@localhost");
        existing.setActivated(true);
        existing.setAuthorities(new HashSet<>(Set.of(studentAuth)));

        AdminUserDTO updateDto = new AdminUserDTO(existing);
        updateDto.setActivated(false);

        when(userRepository.findById(3L)).thenReturn(Optional.of(existing));
        when(authorityRepository.findById(AuthoritiesConstants.STUDENT)).thenReturn(Optional.of(studentAuth));
        when(
            reservationRepository.countActiveFutureByUserId(
                eq(3L),
                eq(Set.of(ReservationStatus.CONFIRMED, ReservationStatus.PENDING)),
                eq(FIXED_NOW)
            )
        ).thenReturn(0L);

        // Act
        Optional<AdminUserDTO> updated = userService.updateUser(updateDto);

        // Assert
        assertThat(updated).isPresent();
        assertThat(updated.orElseThrow().isActivated()).isFalse();
        assertThat(existing.isActivated()).isFalse();
    }
}
