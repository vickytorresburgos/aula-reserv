package com.aulareserv.service.dto;

import jakarta.validation.constraints.Size;
import java.io.Serial;
import java.io.Serializable;

/**
 * Payload carrying an optional/required reason for reservation rejection or cancellation.
 */
public class ReservationActionReasonDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Size(max = 250)
    private String reason;

    public ReservationActionReasonDTO() {}

    public ReservationActionReasonDTO(String reason) {
        this.reason = reason;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }
}
