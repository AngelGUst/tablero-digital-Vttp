package com.tuorg.vtt.auth;

import org.springframework.http.HttpStatus;

/** Error de negocio con código estable para el cliente. */
public class ApiException extends RuntimeException {
    private final HttpStatus status;
    private final String code;
    private final java.util.Map<String, Object> extra;

    public ApiException(HttpStatus status, String code, String message) {
        this(status, code, message, java.util.Map.of());
    }

    /** {@code extra} se añade al ProblemDetail (p. ej. la lista de campos inválidos o el estado actual en un 409). */
    public ApiException(HttpStatus status, String code, String message, java.util.Map<String, Object> extra) {
        super(message);
        this.status = status;
        this.code = code;
        this.extra = extra;
    }

    public java.util.Map<String, Object> extra() { return extra; }

    public HttpStatus status() { return status; }
    public String code() { return code; }
}
