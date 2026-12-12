package com.aulareserv.service.dto;

import com.aulareserv.domain.enumeration.SpaceStatus;
import jakarta.validation.constraints.NotNull;
import java.io.Serial;
import java.io.Serializable;

/**
 * Request payload to update the operational status of a {@link com.aulareserv.domain.Space}.
 */
public class SpaceStatusUpdateDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @NotNull
    private SpaceStatus status;

    public SpaceStatus getStatus() {
        return status;
    }

    public void setStatus(SpaceStatus status) {
        this.status = status;
    }
}
