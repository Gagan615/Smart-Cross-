package com.smartcross.websocket;

import io.socket.engineio.server.EngineIoWebSocket;
import io.socket.engineio.server.utils.ParseQS;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.util.*;

public class SpringEngineIoWebSocket extends EngineIoWebSocket {
    private static final Logger log = LoggerFactory.getLogger(SpringEngineIoWebSocket.class);

    private final WebSocketSession session;
    private final Map<String, String> query;
    private final Map<String, List<String>> headers;

    public SpringEngineIoWebSocket(WebSocketSession session) {
        this.session = session;
        URI uri = session.getUri();
        String queryString = (uri != null) ? uri.getQuery() : null;
        this.query = (queryString != null) ? ParseQS.decode(queryString) : Collections.emptyMap();
        this.headers = new HashMap<>(session.getHandshakeHeaders());
    }

    @Override
    public Map<String, String> getQuery() {
        return query;
    }

    @Override
    public Map<String, List<String>> getConnectionHeaders() {
        return headers;
    }

    @Override
    public void write(String message) throws IOException {
        if (session.isOpen()) {
            synchronized (session) {
                session.sendMessage(new TextMessage(message));
            }
        }
    }

    @Override
    public void write(byte[] message) throws IOException {
        if (session.isOpen()) {
            synchronized (session) {
                session.sendMessage(new BinaryMessage(ByteBuffer.wrap(message)));
            }
        }
    }

    @Override
    public void close() {
        try {
            if (session.isOpen()) {
                session.close(CloseStatus.NORMAL);
            }
        } catch (IOException e) {
            log.debug("Error closing websocket session: {}", e.getMessage());
        }
    }

    public void onTextMessage(String payload) {
        emit("message", payload);
    }

    public void onBinaryMessage(byte[] payload) {
        emit("message", (Object) payload);
    }

    public void onClose() {
        emit("close");
    }

    public void onError(Throwable ex) {
        emit("error", "websocket error", ex);
    }
}
