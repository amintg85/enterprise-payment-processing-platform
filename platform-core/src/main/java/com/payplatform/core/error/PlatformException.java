package com.payplatform.core.error;

import org.springframework.http.HttpStatus;

/**
 * Base class for expected business failures. Each carries a stable machine-readable code
 * that is returned to API clients in the problem detail body.
 */
public class PlatformException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public PlatformException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    public static PlatformException notFound(String entity, Object id) {
        return new PlatformException(HttpStatus.NOT_FOUND, "NOT_FOUND", entity + " " + id + " not found");
    }

    public static PlatformException conflict(String code, String message) {
        return new PlatformException(HttpStatus.CONFLICT, code, message);
    }

    public static PlatformException businessRule(String code, String message) {
        return new PlatformException(HttpStatus.UNPROCESSABLE_ENTITY, code, message);
    }

    public static PlatformException badRequest(String code, String message) {
        return new PlatformException(HttpStatus.BAD_REQUEST, code, message);
    }

    public static PlatformException forbidden(String message) {
        return new PlatformException(HttpStatus.FORBIDDEN, "FORBIDDEN", message);
    }
}
