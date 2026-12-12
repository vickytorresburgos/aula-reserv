package com.aulareserv.service.mapper;

import com.aulareserv.domain.Space;
import com.aulareserv.domain.enumeration.SpaceStatus;
import com.aulareserv.service.dto.SpaceDTO;
import org.mapstruct.*;

/**
 * MapStruct mapper for the entity {@link Space} and its DTO {@link SpaceDTO}.
 */
@Mapper(componentModel = "spring", imports = { SpaceStatus.class })
public interface SpaceMapper extends EntityMapper<SpaceDTO, Space> {
    @Override
    @Mapping(target = "status", expression = "java(dto.getStatus() != null ? dto.getStatus() : SpaceStatus.AVAILABLE)")
    @Mapping(target = "professorOnly", expression = "java(Boolean.TRUE.equals(dto.getProfessorOnly()))")
    @Mapping(target = "requiresApproval", expression = "java(Boolean.TRUE.equals(dto.getRequiresApproval()))")
    @Mapping(target = "createdBy", ignore = true)
    @Mapping(target = "lastModifiedBy", ignore = true)
    Space toEntity(SpaceDTO dto);

    @Override
    SpaceDTO toDto(Space entity);
}
