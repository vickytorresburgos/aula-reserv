package com.aulareserv.service.dto;

import java.io.Serial;
import java.io.Serializable;
import java.time.Instant;
import java.util.List;

/**
 * Availability response for a specific space within a time range, containing zero personal user data.
 */
public class SpaceAvailabilityDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long spaceId;
    private String spaceCode;
    private String spaceName;
    private Instant from;
    private Instant to;
    private List<SpaceAvailabilitySlotDTO> occupiedSlots;

    public SpaceAvailabilityDTO() {}

    public SpaceAvailabilityDTO(
        Long spaceId,
        String spaceCode,
        String spaceName,
        Instant from,
        Instant to,
        List<SpaceAvailabilitySlotDTO> occupiedSlots
    ) {
        this.spaceId = spaceId;
        this.spaceCode = spaceCode;
        this.spaceName = spaceName;
        this.from = from;
        this.to = to;
        this.occupiedSlots = occupiedSlots;
    }

    public Long getSpaceId() {
        return spaceId;
    }

    public void setSpaceId(Long spaceId) {
        this.spaceId = spaceId;
    }

    public String getSpaceCode() {
        return spaceCode;
    }

    public void setSpaceCode(String spaceCode) {
        this.spaceCode = spaceCode;
    }

    public String getSpaceName() {
        return spaceName;
    }

    public void setSpaceName(String spaceName) {
        this.spaceName = spaceName;
    }

    public Instant getFrom() {
        return from;
    }

    public void setFrom(Instant from) {
        this.from = from;
    }

    public Instant getTo() {
        return to;
    }

    public void setTo(Instant to) {
        this.to = to;
    }

    public List<SpaceAvailabilitySlotDTO> getOccupiedSlots() {
        return occupiedSlots;
    }

    public void setOccupiedSlots(List<SpaceAvailabilitySlotDTO> occupiedSlots) {
        this.occupiedSlots = occupiedSlots;
    }
}
