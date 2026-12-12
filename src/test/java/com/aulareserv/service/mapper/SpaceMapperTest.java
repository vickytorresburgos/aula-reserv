package com.aulareserv.service.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import com.aulareserv.domain.Space;
import com.aulareserv.domain.enumeration.SpaceStatus;
import com.aulareserv.domain.enumeration.SpaceType;
import com.aulareserv.service.dto.SpaceDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

class SpaceMapperTest {

    private SpaceMapper spaceMapper;

    @BeforeEach
    void setUp() {
        spaceMapper = Mappers.getMapper(SpaceMapper.class);
    }

    @Test
    void shouldConvertSpaceToDtoAndBackWithDefaults() {
        SpaceDTO dto = new SpaceDTO();
        dto.setId(10L);
        dto.setCode("AULA-201");
        dto.setName("Aula 201");
        dto.setType(SpaceType.CLASSROOM);
        dto.setLocation("Edificio B - Piso 2");
        dto.setCapacity(35);
        dto.setDescription("Proyector disponible");
        // status, professorOnly, requiresApproval left null to test safe defaults

        Space entity = spaceMapper.toEntity(dto);
        assertThat(entity.getId()).isEqualTo(10L);
        assertThat(entity.getCode()).isEqualTo("AULA-201");
        assertThat(entity.getStatus()).isEqualTo(SpaceStatus.AVAILABLE);
        assertThat(entity.getProfessorOnly()).isFalse();
        assertThat(entity.getRequiresApproval()).isFalse();

        SpaceDTO back = spaceMapper.toDto(entity);
        assertThat(back.getCode()).isEqualTo("AULA-201");
        assertThat(back.getType()).isEqualTo(SpaceType.CLASSROOM);
        assertThat(back.getCapacity()).isEqualTo(35);
        assertThat(back.getStatus()).isEqualTo(SpaceStatus.AVAILABLE);
    }
}
