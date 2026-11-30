package com.smartcross.websocket;

import io.socket.engineio.server.EngineIoServer;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.*;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class EngineIoWebSocketHandler implements WebSocketHandler {
    private final EngineIoServer engineIoServer;
    private final Map<String, SpringEngineIoWebSocket> webSockets = new ConcurrentHashMap<>();

    public EngineIoWebSocketHandler(EngineIoServer engineIoServer) {
        this.engineIoServer = engineIoServer;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        SpringEngineIoWebSocket webSocket = new SpringEngineIoWebSocket(session);
        webSockets.put(session.getId(), webSocket);
        engineIoServer.handleWebSocket(webSocket);
    }

    @Override
    public void handleMessage(WebSocketSession session, WebSocketMessage<?> message) {
        SpringEngineIoWebSocket webSocket = webSockets.get(session.getId());
        if (webSocket != null) {
            if (message instanceof TextMessage tm) {
                webSocket.onTextMessage(tm.getPayload());
            } else if (message instanceof BinaryMessage bm) {
                webSocket.onBinaryMessage(bm.getPayload().array());
            }
        }
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        SpringEngineIoWebSocket webSocket = webSockets.get(session.getId());
        if (webSocket != null) {
            webSocket.onError(exception);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus closeStatus) {
        SpringEngineIoWebSocket webSocket = webSockets.remove(session.getId());
        if (webSocket != null) {
            webSocket.onClose();
        }
    }

    @Override
    public boolean supportsPartialMessages() {
        return false;
    }
}
