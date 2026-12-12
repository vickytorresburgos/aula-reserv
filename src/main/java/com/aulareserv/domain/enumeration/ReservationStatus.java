package com.aulareserv.domain.enumeration;

/**
 * Lifecycle status of a reservation (ADR-02).
 */
public enum ReservationStatus {
    PENDING,
    CONFIRMED,
    REJECTED,
    CANCELLED,
    COMPLETED,
}
