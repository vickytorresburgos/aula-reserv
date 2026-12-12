package com.aulareserv.service.mapper;

import com.aulareserv.domain.Reservation;
import com.aulareserv.domain.enumeration.ReservationStatus;
import com.aulareserv.service.dto.ReservationDTO;
import java.time.Instant;
import org.mapstruct.*;

/**
 * MapStruct mapper for the entity {@link Reservation} and its DTO {@link ReservationDTO}.
 */
@Mapper(componentModel = "spring")
public interface ReservationMapper extends EntityMapper<ReservationDTO, Reservation> {
    @Override
    @Mapping(target = "spaceId", source = "space.id")
    @Mapping(target = "spaceCode", source = "space.code")
    @Mapping(target = "spaceName", source = "space.name")
    @Mapping(target = "spaceType", source = "space.type")
    @Mapping(target = "userId", source = "user.id")
    @Mapping(target = "userLogin", source = "user.login")
    ReservationDTO toDto(Reservation entity);

    @Override
    @Mapping(target = "space", ignore = true)
    @Mapping(target = "user", ignore = true)
    @Mapping(target = "createdBy", ignore = true)
    @Mapping(target = "lastModifiedBy", ignore = true)
    @Mapping(target = "lastModifiedDate", ignore = true)
    Reservation toEntity(ReservationDTO dto);

    default ReservationDTO toDto(Reservation entity, Instant now) {
        ReservationDTO dto = toDto(entity);
        if (dto != null && entity != null) {
            dto.setStatus(resolveEffectiveStatus(entity, now));
        }
        return dto;
    }

    default ReservationStatus resolveEffectiveStatus(Reservation entity, Instant now) {
        if (
            entity.getStatus() == ReservationStatus.CONFIRMED &&
            entity.getEndTime() != null &&
            now != null &&
            !entity.getEndTime().isAfter(now)
        ) {
            return ReservationStatus.COMPLETED;
        }
        return entity.getStatus();
    }
}
