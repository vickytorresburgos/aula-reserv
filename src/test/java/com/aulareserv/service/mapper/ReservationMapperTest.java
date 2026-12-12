package com.aulareserv.service.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import com.aulareserv.domain.Reservation;
import com.aulareserv.domain.Space;
import com.aulareserv.domain.User;
import com.aulareserv.domain.enumeration.ReservationStatus;
import com.aulareserv.domain.enumeration.SpaceType;
import com.aulareserv.service.dto.ReservationDTO;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

class ReservationMapperTest {

    private ReservationMapper reservationMapper;

    @BeforeEach
    void setUp() {
        reservationMapper = Mappers.getMapper(ReservationMapper.class);
    }

    @Test
    void shouldMapSpaceAndUserRelationsAndResolveCompletedStatus() {
        Space space = new Space().id(5L).code("LAB-03").name("Laboratorio 3").type(SpaceType.LABORATORY);
        User user = new User();
        user.setId(2L);
        user.setLogin("teacher");

        Instant start = Instant.parse("2026-12-10T13:00:00Z");
        Instant end = Instant.parse("2026-12-10T15:00:00Z");

        Reservation entity = new Reservation()
            .id(42L)
            .space(space)
            .user(user)
            .startTime(start)
            .endTime(end)
            .status(ReservationStatus.CONFIRMED)
            .purpose("Clase de redes");

        // Before endTime -> CONFIRMED
        ReservationDTO activeDto = reservationMapper.toDto(entity, Instant.parse("2026-12-10T14:00:00Z"));
        assertThat(activeDto.getId()).isEqualTo(42L);
        assertThat(activeDto.getSpaceId()).isEqualTo(5L);
        assertThat(activeDto.getSpaceCode()).isEqualTo("LAB-03");
        assertThat(activeDto.getSpaceType()).isEqualTo(SpaceType.LABORATORY);
        assertThat(activeDto.getUserId()).isEqualTo(2L);
        assertThat(activeDto.getUserLogin()).isEqualTo("teacher");
        assertThat(activeDto.getStatus()).isEqualTo(ReservationStatus.CONFIRMED);

        // After endTime -> derived COMPLETED
        ReservationDTO completedDto = reservationMapper.toDto(entity, Instant.parse("2026-12-10T16:00:00Z"));
        assertThat(completedDto.getStatus()).isEqualTo(ReservationStatus.COMPLETED);
    }
}
