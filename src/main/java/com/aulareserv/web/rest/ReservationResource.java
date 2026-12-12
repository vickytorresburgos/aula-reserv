package com.aulareserv.web.rest;

import com.aulareserv.domain.enumeration.ReservationStatus;
import com.aulareserv.service.ReservationService;
import com.aulareserv.service.dto.CreateReservationRequestDTO;
import com.aulareserv.service.dto.ReservationActionReasonDTO;
import com.aulareserv.service.dto.ReservationDTO;
import com.aulareserv.service.dto.SpaceAvailabilityDTO;
import jakarta.validation.Valid;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Instant;
import java.util.List;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import tech.jhipster.web.util.HeaderUtil;
import tech.jhipster.web.util.PaginationUtil;

/**
 * REST controller for managing {@link com.aulareserv.domain.Reservation} lifecycle.
 */
@RestController
@RequestMapping("/api/reservations")
public class ReservationResource {

    private static final String ENTITY_NAME = "reservation";

    @Value("${jhipster.clientApp.name}")
    private String applicationName;

    private final ReservationService reservationService;

    public ReservationResource(ReservationService reservationService) {
        this.reservationService = reservationService;
    }

    /**
     * {@code POST /api/reservations} : Create a reservation for the currently authenticated user.
     */
    @PostMapping("")
    @PreAuthorize("hasAnyAuthority('ROLE_STUDENT', 'ROLE_TEACHER', 'ROLE_ADMIN')")
    public ResponseEntity<ReservationDTO> createReservation(@Valid @RequestBody CreateReservationRequestDTO request)
        throws URISyntaxException {
        ReservationDTO result = reservationService.create(request);
        return ResponseEntity.created(new URI("/api/reservations/" + result.getId()))
            .headers(HeaderUtil.createEntityCreationAlert(applicationName, true, ENTITY_NAME, result.getId().toString()))
            .body(result);
    }

    /**
     * {@code GET /api/reservations/my} : List reservations belonging to the authenticated user.
     */
    @GetMapping("/my")
    @PreAuthorize("hasAnyAuthority('ROLE_STUDENT', 'ROLE_TEACHER', 'ROLE_ADMIN')")
    public ResponseEntity<List<ReservationDTO>> getMyReservations(
        @RequestParam(name = "status", required = false) ReservationStatus status,
        @RequestParam(name = "from", required = false) Instant from,
        @RequestParam(name = "to", required = false) Instant to,
        @ParameterObject Pageable pageable
    ) {
        Page<ReservationDTO> page = reservationService.findMyReservations(status, from, to, pageable);
        HttpHeaders headers = PaginationUtil.generatePaginationHttpHeaders(ServletUriComponentsBuilder.fromCurrentRequest(), page);
        return ResponseEntity.ok().headers(headers).body(page.getContent());
    }

    /**
     * {@code GET /api/reservations} : Global reservation listing for administrators.
     */
    @GetMapping("")
    @PreAuthorize("hasAuthority('ROLE_ADMIN')")
    public ResponseEntity<List<ReservationDTO>> getAllReservations(
        @RequestParam(name = "spaceId", required = false) Long spaceId,
        @RequestParam(name = "userId", required = false) Long userId,
        @RequestParam(name = "status", required = false) ReservationStatus status,
        @RequestParam(name = "from", required = false) Instant from,
        @RequestParam(name = "to", required = false) Instant to,
        @ParameterObject Pageable pageable
    ) {
        Page<ReservationDTO> page = reservationService.findAllAdmin(spaceId, userId, status, from, to, pageable);
        HttpHeaders headers = PaginationUtil.generatePaginationHttpHeaders(ServletUriComponentsBuilder.fromCurrentRequest(), page);
        return ResponseEntity.ok().headers(headers).body(page.getContent());
    }

    /**
     * {@code GET /api/reservations/availability} : Check confirmed occupied intervals for a space without exposing user PII.
     */
    @GetMapping("/availability")
    @PreAuthorize("hasAnyAuthority('ROLE_STUDENT', 'ROLE_TEACHER', 'ROLE_ADMIN')")
    public ResponseEntity<SpaceAvailabilityDTO> getAvailability(
        @RequestParam(name = "spaceId") Long spaceId,
        @RequestParam(name = "from") Instant from,
        @RequestParam(name = "to") Instant to
    ) {
        return ResponseEntity.ok(reservationService.getSpaceAvailability(spaceId, from, to));
    }

    /**
     * {@code GET /api/reservations/{id}} : Get a reservation by id (ownership enforced in service layer).
     */
    @GetMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('ROLE_STUDENT', 'ROLE_TEACHER', 'ROLE_ADMIN')")
    public ResponseEntity<ReservationDTO> getReservation(@PathVariable("id") Long id) {
        return ResponseEntity.ok(reservationService.findOne(id));
    }

    /**
     * {@code POST /api/reservations/{id}/cancel} : Cancel an active reservation (own or administrative).
     */
    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAnyAuthority('ROLE_STUDENT', 'ROLE_TEACHER', 'ROLE_ADMIN')")
    public ResponseEntity<ReservationDTO> cancelReservation(
        @PathVariable("id") Long id,
        @Valid @RequestBody(required = false) ReservationActionReasonDTO body
    ) {
        String reason = body != null ? body.getReason() : null;
        ReservationDTO result = reservationService.cancel(id, reason);
        return ResponseEntity.ok()
            .headers(HeaderUtil.createEntityUpdateAlert(applicationName, true, ENTITY_NAME, result.getId().toString()))
            .body(result);
    }

    /**
     * {@code POST /api/reservations/{id}/approve} : Approve a PENDING reservation (ADR-02). Restricted to ROLE_ADMIN.
     */
    @PostMapping("/{id}/approve")
    @PreAuthorize("hasAuthority('ROLE_ADMIN')")
    public ResponseEntity<ReservationDTO> approveReservation(@PathVariable("id") Long id) {
        ReservationDTO result = reservationService.approve(id);
        return ResponseEntity.ok()
            .headers(HeaderUtil.createEntityUpdateAlert(applicationName, true, ENTITY_NAME, result.getId().toString()))
            .body(result);
    }

    /**
     * {@code POST /api/reservations/{id}/reject} : Reject a PENDING reservation with mandatory reason (ADR-02). Restricted to ROLE_ADMIN.
     */
    @PostMapping("/{id}/reject")
    @PreAuthorize("hasAuthority('ROLE_ADMIN')")
    public ResponseEntity<ReservationDTO> rejectReservation(
        @PathVariable("id") Long id,
        @Valid @RequestBody(required = false) ReservationActionReasonDTO body
    ) {
        String reason = body != null ? body.getReason() : null;
        ReservationDTO result = reservationService.reject(id, reason);
        return ResponseEntity.ok()
            .headers(HeaderUtil.createEntityUpdateAlert(applicationName, true, ENTITY_NAME, result.getId().toString()))
            .body(result);
    }
}
