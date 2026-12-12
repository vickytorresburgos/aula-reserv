package com.aulareserv.service.logging;

import static net.logstash.logback.argument.StructuredArguments.kv;

import java.util.ArrayList;
import java.util.List;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Centralized structured audit & observability event logger for AulaReserv.
 *
 * Guarantees:
 * - Uniform top-level JSON fields (`event`, `reservationId`, `spaceId`, `userLogin`, `errorKey`, etc.).
 * - Transaction consistency: successful domain mutations are emitted strictly on `afterCommit` when
 *   executed inside an active Spring transaction, preventing phantom success logs on rollback.
 * - Security hygiene: never accepts or emits passwords, JWTs, Authorization headers, or unnecessary PII.
 */
@Component
public class AuditEventLogger {

    public static final String EVENT_RESERVATION_CREATED = "RESERVATION_CREATED";
    public static final String EVENT_RESERVATION_APPROVED = "RESERVATION_APPROVED";
    public static final String EVENT_RESERVATION_REJECTED = "RESERVATION_REJECTED";
    public static final String EVENT_RESERVATION_CANCELLED = "RESERVATION_CANCELLED";
    public static final String EVENT_RESERVATION_CONFLICT = "RESERVATION_CONFLICT";
    public static final String EVENT_INVALID_RESERVATION = "INVALID_RESERVATION";
    public static final String EVENT_ACCESS_DENIED = "ACCESS_DENIED";
    public static final String EVENT_AUTHENTICATION_FAILED = "AUTHENTICATION_FAILED";
    public static final String EVENT_APPLICATION_ERROR = "APPLICATION_ERROR";

    private static final Logger LOG = LoggerFactory.getLogger("com.aulareserv.audit");
    private static final String CORRELATION_ID_KEY = "correlationId";

    public void reservationCreated(Long reservationId, Long spaceId, String userLogin, String status) {
        emitAfterCommit(() ->
            LOG.info(
                "Reservation created",
                kv("event", EVENT_RESERVATION_CREATED),
                kv("reservationId", reservationId),
                kv("spaceId", spaceId),
                kv("userLogin", safeLogin(userLogin)),
                kv("status", status)
            )
        );
    }

    public void reservationApproved(Long reservationId, Long spaceId, String ownerLogin, String reviewedBy) {
        emitAfterCommit(() ->
            LOG.info(
                "Reservation approved",
                kv("event", EVENT_RESERVATION_APPROVED),
                kv("reservationId", reservationId),
                kv("spaceId", spaceId),
                kv("userLogin", safeLogin(ownerLogin)),
                kv("reviewedBy", safeLogin(reviewedBy))
            )
        );
    }

    public void reservationRejected(Long reservationId, Long spaceId, String ownerLogin, String reviewedBy) {
        emitAfterCommit(() ->
            LOG.info(
                "Reservation rejected",
                kv("event", EVENT_RESERVATION_REJECTED),
                kv("reservationId", reservationId),
                kv("spaceId", spaceId),
                kv("userLogin", safeLogin(ownerLogin)),
                kv("reviewedBy", safeLogin(reviewedBy))
            )
        );
    }

    public void reservationCancelled(Long reservationId, Long spaceId, String ownerLogin, String cancelledBy, boolean adminAction) {
        emitAfterCommit(() ->
            LOG.info(
                "Reservation cancelled",
                kv("event", EVENT_RESERVATION_CANCELLED),
                kv("reservationId", reservationId),
                kv("spaceId", spaceId),
                kv("userLogin", safeLogin(ownerLogin)),
                kv("cancelledBy", safeLogin(cancelledBy)),
                kv("adminAction", adminAction)
            )
        );
    }

    public void reservationConflict(Long reservationId, Long spaceId, String userLogin, String errorKey, String message) {
        List<Object> args = new ArrayList<>();
        args.add(kv("event", EVENT_RESERVATION_CONFLICT));
        if (reservationId != null) {
            args.add(kv("reservationId", reservationId));
        }
        if (spaceId != null) {
            args.add(kv("spaceId", spaceId));
        }
        if (StringUtils.isNotBlank(userLogin)) {
            args.add(kv("userLogin", safeLogin(userLogin)));
        }
        if (StringUtils.isNotBlank(errorKey)) {
            args.add(kv("errorKey", errorKey));
        }
        LOG.warn(StringUtils.defaultIfBlank(message, "Reservation conflict"), args.toArray());
    }

    public void invalidReservation(Long spaceId, String userLogin, String errorKey, String message) {
        List<Object> args = new ArrayList<>();
        args.add(kv("event", EVENT_INVALID_RESERVATION));
        if (spaceId != null) {
            args.add(kv("spaceId", spaceId));
        }
        if (StringUtils.isNotBlank(userLogin)) {
            args.add(kv("userLogin", safeLogin(userLogin)));
        }
        if (StringUtils.isNotBlank(errorKey)) {
            args.add(kv("errorKey", errorKey));
        }
        LOG.warn(StringUtils.defaultIfBlank(message, "Invalid reservation request"), args.toArray());
    }

    public void accessDenied(String userLogin, String httpMethod, String path, Long reservationId, Long spaceId, String reason) {
        List<Object> args = new ArrayList<>();
        args.add(kv("event", EVENT_ACCESS_DENIED));
        args.add(kv("userLogin", safeLogin(userLogin)));
        if (StringUtils.isNotBlank(httpMethod)) {
            args.add(kv("httpMethod", httpMethod));
        }
        if (StringUtils.isNotBlank(path)) {
            args.add(kv("path", path));
        }
        if (reservationId != null) {
            args.add(kv("reservationId", reservationId));
        }
        if (spaceId != null) {
            args.add(kv("spaceId", spaceId));
        }
        if (StringUtils.isNotBlank(reason)) {
            args.add(kv("reason", reason));
        }
        LOG.warn("Access denied", args.toArray());
    }

    public void authenticationFailed(String attemptedLogin, String httpMethod, String path, String reason) {
        List<Object> args = new ArrayList<>();
        args.add(kv("event", EVENT_AUTHENTICATION_FAILED));
        args.add(kv("userLogin", safeLogin(attemptedLogin)));
        if (StringUtils.isNotBlank(httpMethod)) {
            args.add(kv("httpMethod", httpMethod));
        }
        if (StringUtils.isNotBlank(path)) {
            args.add(kv("path", path));
        }
        if (StringUtils.isNotBlank(reason)) {
            args.add(kv("reason", reason));
        }
        LOG.warn("Authentication failed", args.toArray());
    }

    public void applicationError(String httpMethod, String path, int status, String message, Throwable ex) {
        List<Object> args = new ArrayList<>();
        args.add(kv("event", EVENT_APPLICATION_ERROR));
        if (StringUtils.isNotBlank(httpMethod)) {
            args.add(kv("httpMethod", httpMethod));
        }
        if (StringUtils.isNotBlank(path)) {
            args.add(kv("path", path));
        }
        args.add(kv("httpStatus", status));
        if (ex != null) {
            args.add(ex);
        }
        LOG.error(StringUtils.defaultIfBlank(message, "Unhandled application error"), args.toArray());
    }

    private void emitAfterCommit(Runnable logAction) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            String capturedCorrelationId = MDC.get(CORRELATION_ID_KEY);
            TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        String previous = MDC.get(CORRELATION_ID_KEY);
                        try {
                            if (capturedCorrelationId != null) {
                                MDC.put(CORRELATION_ID_KEY, capturedCorrelationId);
                            }
                            logAction.run();
                        } finally {
                            if (previous != null) {
                                MDC.put(CORRELATION_ID_KEY, previous);
                            } else {
                                MDC.remove(CORRELATION_ID_KEY);
                            }
                        }
                    }
                }
            );
        } else {
            logAction.run();
        }
    }

    private String safeLogin(String login) {
        if (StringUtils.isBlank(login)) {
            return "anonymous";
        }
        String sanitized = login.replaceAll("[\\r\\n\\t]", "").trim();
        return sanitized.length() > 50 ? sanitized.substring(0, 50) : sanitized;
    }
}
