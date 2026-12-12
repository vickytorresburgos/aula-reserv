package com.aulareserv.service.logging;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.OutputStreamAppender;
import com.aulareserv.config.LoggingConfiguration;
import com.aulareserv.web.filter.CorrelationIdFilter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Unit tests for structured JSON stdout encoding, request correlation ID propagation,
 * transaction-consistent audit logging, and absence of secrets/PII.
 */
class StructuredLoggingTest {

    private final ObjectMapper om = new ObjectMapper();
    private final AuditEventLogger auditEventLogger = new AuditEventLogger();
    private ByteArrayOutputStream capturedOut;
    private OutputStreamAppender<ILoggingEvent> captureAppender;
    private Logger auditLogger;

    @BeforeEach
    void setUp() {
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        capturedOut = new ByteArrayOutputStream();
        captureAppender = new OutputStreamAppender<>();
        captureAppender.setContext(context);
        captureAppender.setName("TEST_JSON_CAPTURE");
        captureAppender.setEncoder(LoggingConfiguration.createJsonEncoder(context, "{\"application\":\"aulareserv\"}"));
        captureAppender.setOutputStream(capturedOut);
        captureAppender.start();

        auditLogger = context.getLogger("com.aulareserv.audit");
        auditLogger.addAppender(captureAppender);
    }

    @AfterEach
    void tearDown() {
        auditLogger.detachAppender(captureAppender);
        captureAppender.stop();
        MDC.clear();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void shouldEmitAllNineRequiredEventsAsValidJsonWithExpectedFieldsAndLevels() throws Exception {
        // Arrange
        MDC.put(CorrelationIdFilter.CORRELATION_ID_MDC_KEY, "req-corr-001");

        // Act
        auditEventLogger.reservationCreated(11L, 3L, "teacher", "PENDING");
        auditEventLogger.reservationApproved(11L, 3L, "teacher", "admin");
        auditEventLogger.reservationRejected(12L, 3L, "student", "admin");
        auditEventLogger.reservationCancelled(11L, 3L, "teacher", "teacher", false);
        auditEventLogger.reservationConflict(12L, 3L, "admin", "reservation.overlap", "Reservation time conflict");
        auditEventLogger.invalidReservation(3L, "student", "reservation.time.in.past", "Reservation startTime must be in the future");
        auditEventLogger.accessDenied("student", "POST", "/api/spaces", null, 3L, "space.professor.only");
        auditEventLogger.authenticationFailed("student", "POST", "/api/authenticate", "BadCredentialsException");
        auditEventLogger.applicationError("GET", "/api/boom", 500, "Internal Server Error", new IllegalStateException("boom"));

        // Assert
        String output = capturedOut.toString(StandardCharsets.UTF_8).trim();
        List<JsonNode> records = output
            .lines()
            .map(line -> {
                try {
                    return om.readTree(line);
                } catch (Exception e) {
                    throw new RuntimeException("Invalid JSON line: " + line, e);
                }
            })
            .toList();

        assertThat(records).hasSize(9);
        assertThat(records).allSatisfy(node -> {
            assertThat(node.get("timestamp").asText()).endsWith("Z");
            assertThat(node.get("application").asText()).isEqualTo("aulareserv");
            assertThat(node.get("correlationId").asText()).isEqualTo("req-corr-001");
            assertThat(node.hasNonNull("message")).isTrue();
        });

        assertThat(records.get(0).get("event").asText()).isEqualTo("RESERVATION_CREATED");
        assertThat(records.get(0).get("level").asText()).isEqualTo("INFO");
        assertThat(records.get(0).get("reservationId").asLong()).isEqualTo(11L);
        assertThat(records.get(0).get("spaceId").asLong()).isEqualTo(3L);

        assertThat(records.get(1).get("event").asText()).isEqualTo("RESERVATION_APPROVED");
        assertThat(records.get(1).get("level").asText()).isEqualTo("INFO");

        assertThat(records.get(2).get("event").asText()).isEqualTo("RESERVATION_REJECTED");
        assertThat(records.get(2).get("level").asText()).isEqualTo("INFO");

        assertThat(records.get(3).get("event").asText()).isEqualTo("RESERVATION_CANCELLED");
        assertThat(records.get(3).get("level").asText()).isEqualTo("INFO");

        assertThat(records.get(4).get("event").asText()).isEqualTo("RESERVATION_CONFLICT");
        assertThat(records.get(4).get("level").asText()).isEqualTo("WARN");
        assertThat(records.get(4).get("reservationId").asLong()).isEqualTo(12L);
        assertThat(records.get(4).get("spaceId").asLong()).isEqualTo(3L);

        assertThat(records.get(5).get("event").asText()).isEqualTo("INVALID_RESERVATION");
        assertThat(records.get(5).get("level").asText()).isEqualTo("WARN");

        assertThat(records.get(6).get("event").asText()).isEqualTo("ACCESS_DENIED");
        assertThat(records.get(6).get("level").asText()).isEqualTo("WARN");

        assertThat(records.get(7).get("event").asText()).isEqualTo("AUTHENTICATION_FAILED");
        assertThat(records.get(7).get("level").asText()).isEqualTo("WARN");

        assertThat(records.get(8).get("event").asText()).isEqualTo("APPLICATION_ERROR");
        assertThat(records.get(8).get("level").asText()).isEqualTo("ERROR");

        // Security hygiene: never contains sensitive field names
        assertThat(output).doesNotContain("Authorization").doesNotContain("Bearer ").doesNotContain("password");
    }

    @Test
    void shouldEmitSuccessEventsOnlyAfterTransactionCommitAndNotOnRollback() throws Exception {
        // Arrange: active Spring transaction synchronization
        MDC.put(CorrelationIdFilter.CORRELATION_ID_MDC_KEY, "tx-corr-999");
        TransactionSynchronizationManager.initSynchronization();

        // Act: log inside TX before commit -> nothing emitted yet
        auditEventLogger.reservationCreated(42L, 7L, "teacher", "PENDING");
        assertThat(capturedOut.toString(StandardCharsets.UTF_8)).isBlank();

        // Rollback simulation: clear synchronization without calling afterCommit -> still nothing emitted
        TransactionSynchronizationManager.clearSynchronization();
        assertThat(capturedOut.toString(StandardCharsets.UTF_8)).isBlank();

        // Now test commit path
        TransactionSynchronizationManager.initSynchronization();
        auditEventLogger.reservationApproved(42L, 7L, "teacher", "admin");
        assertThat(capturedOut.toString(StandardCharsets.UTF_8)).isBlank();

        // Simulate commit after MDC cleared on thread -> captured correlationId is restored
        MDC.clear();
        for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
            sync.afterCommit();
        }
        TransactionSynchronizationManager.clearSynchronization();

        // Assert: emitted strictly after commit with preserved correlationId
        JsonNode committedNode = om.readTree(capturedOut.toString(StandardCharsets.UTF_8).trim());
        assertThat(committedNode.get("event").asText()).isEqualTo("RESERVATION_APPROVED");
        assertThat(committedNode.get("reservationId").asLong()).isEqualTo(42L);
        assertThat(committedNode.get("correlationId").asText()).isEqualTo("tx-corr-999");
    }

    @Test
    void correlationIdFilterShouldPropagateSafeHeaderSanitizeUnsafeInputAndClearMdc() throws Exception {
        // Arrange
        CorrelationIdFilter filter = new CorrelationIdFilter();
        MockHttpServletRequest safeReq = new MockHttpServletRequest("GET", "/api/spaces");
        safeReq.addHeader(CorrelationIdFilter.CORRELATION_ID_HEADER, "client-req-123");
        MockHttpServletResponse safeRes = new MockHttpServletResponse();

        // Act
        filter.doFilter(safeReq, safeRes, (req, res) -> {
            assertThat(MDC.get(CorrelationIdFilter.CORRELATION_ID_MDC_KEY)).isEqualTo("client-req-123");
        });

        // Assert
        assertThat(safeRes.getHeader(CorrelationIdFilter.CORRELATION_ID_HEADER)).isEqualTo("client-req-123");
        assertThat(MDC.get(CorrelationIdFilter.CORRELATION_ID_MDC_KEY)).isNull();

        // Unsafe CRLF injection attempt must be replaced with generated UUID
        MockHttpServletRequest unsafeReq = new MockHttpServletRequest("GET", "/api/spaces");
        unsafeReq.addHeader(CorrelationIdFilter.CORRELATION_ID_HEADER, "bad\r\nid-injection");
        MockHttpServletResponse unsafeRes = new MockHttpServletResponse();
        filter.doFilter(unsafeReq, unsafeRes, new MockFilterChain());

        String generated = unsafeRes.getHeader(CorrelationIdFilter.CORRELATION_ID_HEADER);
        assertThat(generated).isNotBlank().doesNotContain("\r").doesNotContain("\n").isNotEqualTo("bad\r\nid-injection");
        assertThat(MDC.get(CorrelationIdFilter.CORRELATION_ID_MDC_KEY)).isNull();
    }
}
