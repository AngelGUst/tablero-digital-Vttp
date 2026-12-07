package com.tuorg.vtt.ws;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.web.socket.messaging.StompSubProtocolErrorHandler;
import org.springframework.messaging.support.MessageBuilder;

/** Convierte un {@link WsException} en un frame STOMP ERROR con {@code code} (la sesión se cierra tras él). */
public class WsErrorHandler extends StompSubProtocolErrorHandler {

    @Override
    public Message<byte[]> handleClientMessageProcessingError(Message<byte[]> clientMessage, Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof WsException w) {
                StompHeaderAccessor acc = StompHeaderAccessor.create(StompCommand.ERROR);
                acc.setMessage(w.code());
                acc.setLeaveMutable(true);
                String body = "{\"protocolVersion\":1,\"type\":\"ERROR\",\"code\":\"" + w.code() + "\",\"message\":\""
                        + w.getMessage().replace("\"", "'") + "\",\"retryable\":" + w.retryable()
                        + ",\"correlationId\":\"" + UUID.randomUUID() + "\",\"ts\":\"" + Instant.now() + "\"}";
                return MessageBuilder.createMessage(body.getBytes(StandardCharsets.UTF_8), acc.getMessageHeaders());
            }
        }
        return super.handleClientMessageProcessingError(clientMessage, ex);
    }
}
