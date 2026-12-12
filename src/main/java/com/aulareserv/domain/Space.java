package com.aulareserv.domain;

import com.aulareserv.domain.enumeration.SpaceStatus;
import com.aulareserv.domain.enumeration.SpaceType;
import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import java.io.Serial;
import java.io.Serializable;

/**
 * A university space (classroom, laboratory, study room, or auditorium) reservable in AulaReserv.
 */
@Entity
@Table(name = "space")
public class Space extends AbstractAuditingEntity<Long> implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "sequenceGenerator")
    @SequenceGenerator(name = "sequenceGenerator")
    @Column(name = "id")
    private Long id;

    @NotBlank
    @Size(max = 50)
    @Column(name = "code", length = 50, nullable = false, unique = true)
    private String code;

    @NotBlank
    @Size(max = 120)
    @Column(name = "name", length = 120, nullable = false)
    private String name;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "type", length = 30, nullable = false)
    private SpaceType type;

    @NotBlank
    @Size(max = 150)
    @Column(name = "location", length = 150, nullable = false)
    private String location;

    @NotNull
    @Min(1)
    @Column(name = "capacity", nullable = false)
    private Integer capacity;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 30, nullable = false)
    private SpaceStatus status = SpaceStatus.AVAILABLE;

    @Size(max = 500)
    @Column(name = "description", length = 500)
    private String description;

    @NotNull
    @Column(name = "professor_only", nullable = false)
    private Boolean professorOnly = false;

    @NotNull
    @Column(name = "requires_approval", nullable = false)
    private Boolean requiresApproval = false;

    @Override
    public Long getId() {
        return this.id;
    }

    public Space id(Long id) {
        this.setId(id);
        return this;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getCode() {
        return this.code;
    }

    public Space code(String code) {
        this.setCode(code);
        return this;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getName() {
        return this.name;
    }

    public Space name(String name) {
        this.setName(name);
        return this;
    }

    public void setName(String name) {
        this.name = name;
    }

    public SpaceType getType() {
        return this.type;
    }

    public Space type(SpaceType type) {
        this.setType(type);
        return this;
    }

    public void setType(SpaceType type) {
        this.type = type;
    }

    public String getLocation() {
        return this.location;
    }

    public Space location(String location) {
        this.setLocation(location);
        return this;
    }

    public void setLocation(String location) {
        this.location = location;
    }

    public Integer getCapacity() {
        return this.capacity;
    }

    public Space capacity(Integer capacity) {
        this.setCapacity(capacity);
        return this;
    }

    public void setCapacity(Integer capacity) {
        this.capacity = capacity;
    }

    public SpaceStatus getStatus() {
        return this.status;
    }

    public Space status(SpaceStatus status) {
        this.setStatus(status);
        return this;
    }

    public void setStatus(SpaceStatus status) {
        this.status = status;
    }

    public String getDescription() {
        return this.description;
    }

    public Space description(String description) {
        this.setDescription(description);
        return this;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Boolean getProfessorOnly() {
        return this.professorOnly;
    }

    public Space professorOnly(Boolean professorOnly) {
        this.setProfessorOnly(professorOnly);
        return this;
    }

    public void setProfessorOnly(Boolean professorOnly) {
        this.professorOnly = professorOnly;
    }

    public Boolean getRequiresApproval() {
        return this.requiresApproval;
    }

    public Space requiresApproval(Boolean requiresApproval) {
        this.setRequiresApproval(requiresApproval);
        return this;
    }

    public void setRequiresApproval(Boolean requiresApproval) {
        this.requiresApproval = requiresApproval;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Space)) {
            return false;
        }
        return getId() != null && getId().equals(((Space) o).getId());
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }

    @Override
    public String toString() {
        return (
            "Space{" +
            "id=" +
            getId() +
            ", code='" +
            getCode() +
            "'" +
            ", name='" +
            getName() +
            "'" +
            ", type='" +
            getType() +
            "'" +
            ", status='" +
            getStatus() +
            "'" +
            ", professorOnly=" +
            getProfessorOnly() +
            ", requiresApproval=" +
            getRequiresApproval() +
            "}"
        );
    }
}
