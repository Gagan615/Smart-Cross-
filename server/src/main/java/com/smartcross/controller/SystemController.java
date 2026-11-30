package com.smartcross.controller;

import com.smartcross.engine.CorridorEngine;
import com.smartcross.railradar.RailRadarClient;
import com.smartcross.repository.InMemoryStore;
import com.smartcross.security.JwtUtil;
import com.smartcross.services.scheduler.TrainPollingScheduler;
import com.smartcross.simulation.SimulationEngine;
import com.smartcross.websocket.SocketManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

@RestController
public class SystemController {
    private static final Instant STARTED_AT = Instant.now();

    @Value("${spring.profiles.active:dev}")
    private String environment;

    private final CorridorEngine engine;
    private final TrainPollingScheduler scheduler;
    private final SimulationEngine simulation;
    private final RailRadarClient railRadarClient;
    private final SocketManager socketManager;
    private final JwtUtil jwtUtil;
    private final InMemoryStore inMemoryStore;

    public SystemController(CorridorEngine engine,
                            TrainPollingScheduler scheduler,
                            SimulationEngine simulation,
                            RailRadarClient railRadarClient,
                            SocketManager socketManager,
                            JwtUtil jwtUtil,
                            InMemoryStore inMemoryStore) {
        this.engine = engine;
        this.scheduler = scheduler;
        this.simulation = simulation;
        this.railRadarClient = railRadarClient;
        this.socketManager = socketManager;
        this.jwtUtil = jwtUtil;
        this.inMemoryStore = inMemoryStore;
    }

    @GetMapping("/api/health")
    public ResponseEntity<Map<String, Object>> health() {
        var db = inMemoryStore.getDbStatus();
        boolean healthy = "connected".equals(db.get("state"));
        int status = healthy ? 200 : 503;

        long uptime = Instant.now().getEpochSecond() - STARTED_AT.getEpochSecond();
        Map<String, Object> body = new HashMap<>();
        body.put("status", healthy ? "UP" : "DEGRADED");
        body.put("service", "smartcross-backend");
        body.put("version", "2.0.0");
        body.put("timestamp", Instant.now());
        body.put("uptimeSeconds", uptime);
        body.put("db", db);

        return ResponseEntity.status(status).body(body);
    }

    @GetMapping("/api/system/status")
    public ResponseEntity<Map<String, Object>> status() {
        var schedStatus = scheduler.status();
        Map<String, Object> data = new HashMap<>(engine.systemStatus());
        data.put("environment", environment);
        data.put("db", inMemoryStore.getDbStatus());
        data.put("adminLoginEnabled", jwtUtil.isAdminEnabled());
        data.put("railRadar", railRadarClient.status());
        data.put("scheduler", Map.of("running", schedStatus.get("running"), "lastTickAt", schedStatus.get("lastTickAt") != null ? schedStatus.get("lastTickAt") : ""));
        data.put("simulation", Map.of("running", simulation.isRunning(), "trains", simulation.getTrains().size()));
        data.put("sockets", Map.of("clients", socketManager.clientCount()));
        data.put("startedAt", STARTED_AT);

        return ResponseEntity.ok(Map.of("success", true, "data", data));
    }
}
