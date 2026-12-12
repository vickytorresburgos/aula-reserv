package com.aulareserv.service.dto;

import com.aulareserv.domain.enumeration.ReservationStatus;
import java.io.Serial;
import java.io.Serializable;
import java.time.Instant;

/**
 * PII-free occupied time slot representation for space availability queries (RF-09).
 */
public class SpaceAvailabilitySlotDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Instant startTime;
    private Instant endTime;
    private ReservationStatus status;

    public SpaceAvailabilitySlotDTO() {}

    public SpaceAvailabilitySlotDTO(Instant startTime, Instant endTime, ReservationStatus status) {
        this.startTime = startTime;
        this.endTime = endTime;
        this.status = status;
    }

    public Instant getStartTime() {
        return startTime;
    }

    public void setStartTime(Instant startTime) {
        this.startTime = startTime;
    }

    public Instant getEndTime() {
        return endTime;
    }

    public void setEndTime(Instant endTime) {
        this.endTime = endTime;
    }

    public ReservationStatus getStatus() {
        return status;
    }

    public void setStatus(ReservationStatus status) {
        this.status = status;
    }
}
