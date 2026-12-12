package com.aulareserv.web.rest;

import com.aulareserv.domain.enumeration.SpaceStatus;
import com.aulareserv.domain.enumeration.SpaceType;
import com.aulareserv.service.SpaceService;
import com.aulareserv.service.dto.SpaceAvailabilityDTO;
import com.aulareserv.service.dto.SpaceDTO;
import com.aulareserv.service.dto.SpaceStatusUpdateDTO;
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
 * REST controller for managing university spaces ({@link com.aulareserv.domain.Space}) and availability.
 */
@RestController
@RequestMapping("/api/spaces")
public class SpaceResource {

    private static final String ENTITY_NAME = "space";

    @Value("${jhipster.clientApp.name}")
    private String applicationName;

    private final SpaceService spaceService;

    public SpaceResource(SpaceService spaceService) {
        this.spaceService = spaceService;
    }

    /**
     * {@code POST /api/spaces} : Create a new space. Restricted to ROLE_ADMIN.
     */
    @PostMapping("")
    @PreAuthorize("hasAuthority('ROLE_ADMIN')")
    public ResponseEntity<SpaceDTO> createSpace(@Valid @RequestBody SpaceDTO spaceDTO) throws URISyntaxException {
        SpaceDTO result = spaceService.create(spaceDTO);
        return ResponseEntity.created(new URI("/api/spaces/" + result.getId()))
            .headers(HeaderUtil.createEntityCreationAlert(applicationName, true, ENTITY_NAME, result.getId().toString()))
            .body(result);
    }

    /**
     * {@code PUT /api/spaces/{id}} : Update an existing space. Restricted to ROLE_ADMIN.
     */
    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('ROLE_ADMIN')")
    public ResponseEntity<SpaceDTO> updateSpace(@PathVariable("id") Long id, @Valid @RequestBody SpaceDTO spaceDTO) {
        SpaceDTO result = spaceService.update(id, spaceDTO);
        return ResponseEntity.ok()
            .headers(HeaderUtil.createEntityUpdateAlert(applicationName, true, ENTITY_NAME, result.getId().toString()))
            .body(result);
    }

    /**
     * {@code PATCH /api/spaces/{id}/status} : Update operational status of a space. Restricted to ROLE_ADMIN.
     */
    @PatchMapping("/{id}/status")
    @PreAuthorize("hasAuthority('ROLE_ADMIN')")
    public ResponseEntity<SpaceDTO> updateSpaceStatus(@PathVariable("id") Long id, @Valid @RequestBody SpaceStatusUpdateDTO statusUpdate) {
        SpaceDTO result = spaceService.updateStatus(id, statusUpdate.getStatus());
        return ResponseEntity.ok()
            .headers(HeaderUtil.createEntityUpdateAlert(applicationName, true, ENTITY_NAME, result.getId().toString()))
            .body(result);
    }

    /**
     * {@code DELETE /api/spaces/{id}} : Delete a space if it has no reservation history (RN-04). Restricted to ROLE_ADMIN.
     */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('ROLE_ADMIN')")
    public ResponseEntity<Void> deleteSpace(@PathVariable("id") Long id) {
        spaceService.delete(id);
        return ResponseEntity.noContent()
            .headers(HeaderUtil.createEntityDeletionAlert(applicationName, true, ENTITY_NAME, id.toString()))
            .build();
    }

    /**
     * {@code GET /api/spaces} : List spaces with optional filters and availability range.
     */
    @GetMapping("")
    @PreAuthorize("hasAnyAuthority('ROLE_STUDENT', 'ROLE_TEACHER', 'ROLE_ADMIN')")
    public ResponseEntity<List<SpaceDTO>> getAllSpaces(
        @RequestParam(name = "type", required = false) SpaceType type,
        @RequestParam(name = "minCapacity", required = false) Integer minCapacity,
        @RequestParam(name = "location", required = false) String location,
        @RequestParam(name = "search", required = false) String search,
        @RequestParam(name = "status", required = false) SpaceStatus status,
        @RequestParam(name = "availableFrom", required = false) Instant availableFrom,
        @RequestParam(name = "availableTo", required = false) Instant availableTo,
        @ParameterObject Pageable pageable
    ) {
        Page<SpaceDTO> page = spaceService.findAll(type, minCapacity, location, search, status, availableFrom, availableTo, pageable);
        HttpHeaders headers = PaginationUtil.generatePaginationHttpHeaders(ServletUriComponentsBuilder.fromCurrentRequest(), page);
        return ResponseEntity.ok().headers(headers).body(page.getContent());
    }

    /**
     * {@code GET /api/spaces/{id}} : Get a space by id (respecting RN-03 visibility).
     */
    @GetMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('ROLE_STUDENT', 'ROLE_TEACHER', 'ROLE_ADMIN')")
    public ResponseEntity<SpaceDTO> getSpace(@PathVariable("id") Long id) {
        return ResponseEntity.ok(spaceService.findOne(id));
    }

    /**
     * {@code GET /api/spaces/{id}/availability} : Get occupied intervals for a space without user PII (RF-09).
     */
    @GetMapping("/{id}/availability")
    @PreAuthorize("hasAnyAuthority('ROLE_STUDENT', 'ROLE_TEACHER', 'ROLE_ADMIN')")
    public ResponseEntity<SpaceAvailabilityDTO> getSpaceAvailability(
        @PathVariable("id") Long id,
        @RequestParam(name = "from") Instant from,
        @RequestParam(name = "to") Instant to
    ) {
        return ResponseEntity.ok(spaceService.getAvailability(id, from, to));
    }
}
