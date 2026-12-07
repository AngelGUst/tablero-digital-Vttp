package com.tuorg.vtt.ws;

import org.springframework.messaging.MessagingException;

/** Error del protocolo con código estable (contracts.md §11.1). */
public class WsException extends MessagingException {
    private final String code;
    private final boolean retryable;
    private final Long retryAfterMs;

    public WsException(String code, String message) { this(code, message, false, null); }

    public WsException(String code, String message, boolean retryable, Long retryAfterMs) {
        super(message);
        this.code = code;
        this.retryable = retryable;
        this.retryAfterMs = retryAfterMs;
    }

    public String code() { return code; }
    public boolean retryable() { return retryable; }
    public Long retryAfterMs() { return retryAfterMs; }
}
