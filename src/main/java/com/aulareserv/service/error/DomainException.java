package com.aulareserv.service.error;

import java.io.Serial;

/**
 * Domain-level exception thrown by the service layer when a business rule or authorization check fails.
 * Translated to RFC 7807 Problem Details by {@code ExceptionTranslator} in the web layer.
 */
public class DomainException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final int statusCode;
    private final String entityName;
    private final String errorKey;

    public DomainException(int statusCode, String entityName, String errorKey, String message) {
        super(message);
        this.statusCode = statusCode;
        this.entityName = entityName;
        this.errorKey = errorKey;
    }

    public int getStatusCode() {
        return statusCode;
    }

    public String getEntityName() {
        return entityName;
    }

    public String getErrorKey() {
        return errorKey;
    }

    public static DomainException badRequest(String entityName, String errorKey, String message) {
        return new DomainException(400, entityName, errorKey, message);
    }

    public static DomainException forbidden(String entityName, String errorKey, String message) {
        return new DomainException(403, entityName, errorKey, message);
    }

    public static DomainException notFound(String entityName, String errorKey, String message) {
        return new DomainException(404, entityName, errorKey, message);
    }

    public static DomainException conflict(String entityName, String errorKey, String message) {
        return new DomainException(409, entityName, errorKey, message);
    }

    public static DomainException unprocessable(String entityName, String errorKey, String message) {
        return new DomainException(422, entityName, errorKey, message);
    }
}
