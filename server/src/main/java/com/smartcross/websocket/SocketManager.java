package com.smartcross.websocket;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.smartcross.config.Constants;
import io.socket.engineio.server.EngineIoServer;
import io.socket.socketio.server.SocketIoNamespace;
import io.socket.socketio.server.SocketIoServer;
import io.socket.socketio.server.SocketIoSocket;
import org.json.JSONArray;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

@Service
public class SocketManager {
    private static final Logger log = LoggerFactory.getLogger(SocketManager.class);

    private final SocketIoServer socketIoServer;
    private final EngineIoServer engineIoServer;
    private final SocketIoNamespace namespace;
    private final ObjectMapper objectMapper;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();

    private final AtomicInteger connections = new AtomicInteger(0);
    private final AtomicLong emitted = new AtomicLong(0);

    private volatile Supplier<Map<String, Object>> snapshotProvider = null;
    private volatile long lastSnapshotEmit = 0;
    private volatile Map<String, Object> pendingSnapshot = null;
    private volatile ScheduledFuture<?> snapshotFuture = null;

    public SocketManager(SocketIoServer socketIoServer, EngineIoServer engineIoServer) {
        this.socketIoServer = socketIoServer;
        this.engineIoServer = engineIoServer;
        this.objectMapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        this.namespace = socketIoServer.namespace("/");

        this.namespace.on("connection", args -> {
            SocketIoSocket socket = (SocketIoSocket) args[0];
            connections.incrementAndGet();
            log.debug("Socket connected: {}", socket.getId());

            if (snapshotProvider != null) {
                try {
                    Map<String, Object> snap = snapshotProvider.get();
                    if (snap != null) {
                        socket.send(Constants.SocketEvents.SNAPSHOT, toJsonArg(snap));
                    }
                } catch (Exception e) {
                    log.error("Failed to send initial snapshot: {}", e.getMessage());
                }
            }

            socket.on("snapshot:request", a -> {
                if (snapshotProvider != null) {
                    try {
                        Map<String, Object> snap = snapshotProvider.get();
                        if (snap != null) {
                            socket.send(Constants.SocketEvents.SNAPSHOT, toJsonArg(snap));
                        }
                    } catch (Exception e) {
                        log.error("Failed to send snapshot on request: {}", e.getMessage());
                    }
                }
            });

            socket.on("disconnect", a -> {
                connections.decrementAndGet();
                log.debug("Socket disconnected: {}", socket.getId());
            });
        });

        log.info("Socket.IO initialized on namespace '/'");
    }

    public void setSnapshotProvider(Supplier<Map<String, Object>> provider) {
        this.snapshotProvider = provider;
    }

    public int clientCount() {
        return Math.max(0, connections.get());
    }

    public Map<String, Object> getStats() {
        return Map.of("connections", connections.get(), "emitted", emitted.get());
    }

    private Object toJsonArg(Object payload) {
        if (payload == null) return JSONObject.NULL;
        if (payload instanceof JSONObject || payload instanceof JSONArray) return payload;
        if (payload instanceof String || payload instanceof Number || payload instanceof Boolean) return payload;
        try {
            String json = objectMapper.writeValueAsString(payload);
            if (json.startsWith("[")) {
                return new JSONArray(json);
            } else if (json.startsWith("{")) {
                return new JSONObject(json);
            } else {
                return json;
            }
        } catch (Exception e) {
            return String.valueOf(payload);
        }
    }

    public void emit(String event, Object payload) {
        if (Constants.SocketEvents.SNAPSHOT.equals(event)) {
            synchronized (this) {
                long now = System.currentTimeMillis();
                long wait = 500 - (now - lastSnapshotEmit);
                @SuppressWarnings("unchecked")
                Map<String, Object> snapMap = (payload instanceof Map) ? (Map<String, Object>) payload : null;
                this.pendingSnapshot = snapMap;

                if (wait <= 0) {
                    flushSnapshot();
                    return;
                }
                if (snapshotFuture == null || snapshotFuture.isDone()) {
                    snapshotFuture = scheduler.schedule(this::flushSnapshot, wait, TimeUnit.MILLISECONDS);
                }
            }
            return;
        }

        try {
            emitted.incrementAndGet();
            namespace.broadcast(null, event, toJsonArg(payload));
        } catch (Exception e) {
            log.warn("Error broadcasting event {}: {}", event, e.getMessage());
        }
    }

    private synchronized void flushSnapshot() {
        if (pendingSnapshot == null) return;
        Map<String, Object> snap = pendingSnapshot;
        pendingSnapshot = null;
        lastSnapshotEmit = System.currentTimeMillis();
        emitted.incrementAndGet();

        try {
            Object snapJson = toJsonArg(snap);
            namespace.broadcast(null, Constants.SocketEvents.SNAPSHOT, snapJson);

            // Derived fine-grained events
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> trains = (List<Map<String, Object>>) snap.get("trains");
            if (trains != null) {
                for (var t : trains) {
                    Map<String, Object> update = new HashMap<>(t);
                    update.put("seq", snap.get("seq"));
                    update.put("mode", snap.get("mode"));
                    namespace.broadcast(null, Constants.SocketEvents.TRAIN_UPDATE, toJsonArg(update));
                }
            }

            @SuppressWarnings("unchecked")
            List<Map<String, Object>> crossings = (List<Map<String, Object>>) snap.get("crossings");
            if (crossings != null) {
                for (var c : crossings) {
                    Map<String, Object> update = new HashMap<>(c);
                    update.put("seq", snap.get("seq"));
                    update.put("mode", snap.get("mode"));
                    namespace.broadcast(null, Constants.SocketEvents.PHATAK_UPDATE, toJsonArg(update));
                }
            }
        } catch (Exception e) {
            log.warn("Error in flushSnapshot: {}", e.getMessage());
        }
    }

    public void close() {
        if (snapshotFuture != null) {
            snapshotFuture.cancel(false);
        }
        scheduler.shutdown();
    }
}
