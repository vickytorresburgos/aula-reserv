package com.aulareserv.repository;

import com.aulareserv.domain.Reservation;
import com.aulareserv.domain.enumeration.ReservationStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Spring Data JPA repository for the {@link Reservation} entity.
 */
@Repository
public interface ReservationRepository extends JpaRepository<Reservation, Long>, JpaSpecificationExecutor<Reservation> {
    @EntityGraph(attributePaths = { "space", "user" })
    Optional<Reservation> findWithDetailsById(Long id);

    @Query("select r.space.id from Reservation r where r.id = :id")
    Optional<Long> findSpaceIdById(@Param("id") Long id);

    @Override
    @EntityGraph(attributePaths = { "space", "user" })
    Page<Reservation> findAll(Specification<Reservation> spec, Pageable pageable);

    boolean existsBySpaceId(Long spaceId);

    @Query("select count(r) from Reservation r where r.space.id = :spaceId and r.status in :statuses and r.endTime > :now")
    long countActiveFutureBySpaceId(
        @Param("spaceId") Long spaceId,
        @Param("statuses") Collection<ReservationStatus> statuses,
        @Param("now") Instant now
    );

    @Query(
        "select count(r) > 0 from Reservation r " +
        "where r.space.id = :spaceId and r.status in :statuses " +
        "and r.startTime < :endTime and r.endTime > :startTime"
    )
    boolean existsOverlappingForSpace(
        @Param("spaceId") Long spaceId,
        @Param("statuses") Collection<ReservationStatus> statuses,
        @Param("startTime") Instant startTime,
        @Param("endTime") Instant endTime
    );

    @Query(
        "select count(r) > 0 from Reservation r " +
        "where r.user.id = :userId and r.status in :statuses " +
        "and r.startTime < :endTime and r.endTime > :startTime"
    )
    boolean existsOverlappingForUser(
        @Param("userId") Long userId,
        @Param("statuses") Collection<ReservationStatus> statuses,
        @Param("startTime") Instant startTime,
        @Param("endTime") Instant endTime
    );

    @Query("select count(r) from Reservation r where r.user.id = :userId and r.status in :statuses and r.endTime > :now")
    long countActiveFutureByUserId(
        @Param("userId") Long userId,
        @Param("statuses") Collection<ReservationStatus> statuses,
        @Param("now") Instant now
    );

    @Query(
        "select r from Reservation r " +
        "where r.space.id = :spaceId and r.status in :statuses " +
        "and r.startTime < :to and r.endTime > :from " +
        "order by r.startTime asc"
    )
    List<Reservation> findOccupyingIntervalsForSpace(
        @Param("spaceId") Long spaceId,
        @Param("statuses") Collection<ReservationStatus> statuses,
        @Param("from") Instant from,
        @Param("to") Instant to
    );
}
