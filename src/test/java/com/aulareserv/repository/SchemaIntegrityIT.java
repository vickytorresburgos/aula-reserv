package com.aulareserv.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aulareserv.IntegrationTest;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * Verifies Liquibase-generated PostgreSQL constraints, foreign keys, indexes, and referential integrity.
 */
@IntegrationTest
class SchemaIntegrityIT {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void liquibaseShouldCreateAllExpectedConstraintsForeignKeysAndIndexes() {
        List<String> constraints = jdbcTemplate.queryForList(
            "SELECT conname FROM pg_constraint WHERE conrelid IN ('space'::regclass, 'reservation'::regclass)",
            String.class
        );

        assertThat(constraints).contains(
            "ux_space_code",
            "ck_space_capacity_positive",
            "fk_reservation_space_id",
            "fk_reservation_user_id",
            "ck_reservation_time_order",
            "ex_reservation_no_overlap"
        );

        List<String> indexes = jdbcTemplate.queryForList(
            "SELECT indexname FROM pg_indexes WHERE tablename IN ('space', 'reservation')",
            String.class
        );

        assertThat(indexes).contains(
            "idx_space_status_type",
            "idx_reservation_space_time",
            "idx_reservation_user_status_time",
            "idx_reservation_status_start"
        );
    }

    @Test
    @Transactional
    void databaseShouldEnforceSpaceCapacityCheckConstraint() {
        assertThatThrownBy(() ->
            jdbcTemplate.update(
                "INSERT INTO space (id, code, name, type, location, capacity, status, professor_only, requires_approval, created_by) " +
                "VALUES (999001, 'BAD-CAP', 'Bad Cap', 'CLASSROOM', 'P1', 0, 'AVAILABLE', false, false, 'system')"
            )
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @Transactional
    void databaseShouldEnforceReservationSpaceForeignKey() {
        assertThatThrownBy(() ->
            jdbcTemplate.update(
                "INSERT INTO reservation (id, space_id, user_id, start_time, end_time, status, purpose, created_by) " +
                "VALUES (999002, 888888, 1, '2026-12-20T13:00:00Z', '2026-12-20T14:00:00Z', 'CONFIRMED', 'FK space check', 'system')"
            )
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @Transactional
    void databaseShouldEnforceReservationUserForeignKey() {
        jdbcTemplate.update(
            "INSERT INTO space (id, code, name, type, location, capacity, status, professor_only, requires_approval, created_by) " +
            "VALUES (999005, 'FK-USER-SP', 'FK User Space', 'CLASSROOM', 'P1', 10, 'AVAILABLE', false, false, 'system')"
        );
        assertThatThrownBy(() ->
            jdbcTemplate.update(
                "INSERT INTO reservation (id, space_id, user_id, start_time, end_time, status, purpose, created_by) " +
                "VALUES (999006, 999005, 888888, '2026-12-20T13:00:00Z', '2026-12-20T14:00:00Z', 'CONFIRMED', 'FK user check', 'system')"
            )
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @Transactional
    void databaseShouldEnforceReservationTimeOrderCheckConstraint() {
        jdbcTemplate.update(
            "INSERT INTO space (id, code, name, type, location, capacity, status, professor_only, requires_approval, created_by) " +
            "VALUES (999003, 'OK-SPACE', 'Ok Space', 'CLASSROOM', 'P1', 10, 'AVAILABLE', false, false, 'system')"
        );
        assertThatThrownBy(() ->
            jdbcTemplate.update(
                "INSERT INTO reservation (id, space_id, user_id, start_time, end_time, status, purpose, created_by) " +
                "VALUES (999004, 999003, 1, '2026-12-20T15:00:00Z', '2026-12-20T14:00:00Z', 'CONFIRMED', 'Time order check', 'system')"
            )
        ).isInstanceOf(DataIntegrityViolationException.class);
    }
}
