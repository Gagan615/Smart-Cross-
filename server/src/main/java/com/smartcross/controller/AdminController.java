package com.smartcross.controller;

import com.smartcross.config.Constants;
import com.smartcross.engine.CorridorEngine;
import com.smartcross.model.AuditLog;
import com.smartcross.railradar.RailRadarClient;
import com.smartcross.repository.InMemoryStore;
import com.smartcross.security.JwtUtil;
import com.smartcross.security.RequireAdmin;
import com.smartcross.services.scheduler.TrainPollingScheduler;
import com.smartcross.websocket.SocketManager;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.*;

@RestController
public class AdminController {
    private final JwtUtil jwtUtil;
    private final CorridorEngine engine;
    private final TrainPollingScheduler scheduler;
    private final RailRadarClient railRadarClient;
    private final SocketManager socketManager;
    private final InMemoryStore inMemoryStore;
    private final com.smartcross.simulation.SimulationEngine simulation;

    public AdminController(JwtUtil jwtUtil,
                           CorridorEngine engine,
                           TrainPollingScheduler scheduler,
                           RailRadarClient railRadarClient,
                           SocketManager socketManager,
                           InMemoryStore inMemoryStore,
                           com.smartcross.simulation.SimulationEngine simulation) {
        this.jwtUtil = jwtUtil;
        this.engine = engine;
        this.scheduler = scheduler;
        this.railRadarClient = railRadarClient;
        this.socketManager = socketManager;
        this.inMemoryStore = inMemoryStore;
        this.simulation = simulation;
    }

    @PostMapping("/api/auth/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody Map<String, Object> body) {
        String password = (String) body.get("password");
        var res = jwtUtil.login(password);
        return ResponseEntity.ok(Map.of("success", true, "data", res));
    }

    @GetMapping("/api/auth/me")
    @RequireAdmin
    public ResponseEntity<Map<String, Object>> me() {
        return ResponseEntity.ok(Map.of("success", true, "data", Map.of("role", "admin")));
    }

    @PutMapping("/api/admin/mode")
    @RequireAdmin
    public ResponseEntity<Map<String, Object>> setMode(@RequestBody Map<String, Object> body) {
        String mode = (String) body.get("mode");
        if (!Constants.Mode.LIVE.equals(mode) && !Constants.Mode.SIMULATION.equals(mode)) {
            throw new IllegalArgumentException("mode must be LIVE or SIMULATION");
        }
        if (Constants.Mode.LIVE.equals(mode) && !railRadarClient.isConfigured()) {
            throw new IllegalArgumentException("LIVE mode requires RAILRADAR_API_KEY on the server");
        }
        if (Constants.Mode.LIVE.equals(mode)) {
            simulation.stop();
            scheduler.start();
        } else {
            simulation.stop();
            scheduler.stop();
        }
        engine.setMode(mode, "admin", "Admin request");
        return ResponseEntity.ok(Map.of("success", true, "data", engine.systemStatus()));
    }

    @GetMapping("/api/admin/metrics")
    @RequireAdmin
    public ResponseEntity<Map<String, Object>> metrics() {
        Instant since = Instant.now().minusSeconds(86400L);
        String mode = engine.getMode();

        long apiCalls = inMemoryStore.getAuditLogs().stream()
                .filter(a -> "EXTERNAL_API".equals(a.category) && a.createdAt != null && !a.createdAt.isBefore(since))
                .count();

        long apiFailures = inMemoryStore.getAuditLogs().stream()
                .filter(a -> "EXTERNAL_API".equals(a.category) && !a.success && a.createdAt != null && !a.createdAt.isBefore(since))
                .count();

        long gateEvents = inMemoryStore.getGateEvents().stream()
                .filter(g -> Objects.equals(mode, g.mode) && g.timestamp != null && !g.timestamp.isBefore(since))
                .count();

        long alerts = inMemoryStore.getAlerts().stream()
                .filter(a -> Objects.equals(mode, a.mode) && a.createdAt != null && !a.createdAt.isBefore(since))
                .count();

        long passages = inMemoryStore.getHistoricalObservations().stream()
                .filter(o -> Objects.equals(mode, o.mode) && o.createdAt != null && !o.createdAt.isBefore(since))
                .count();

        long evaluations = inMemoryStore.getPredictionEvaluations().stream()
                .filter(e -> Objects.equals(mode, e.mode) && e.evaluatedAt != null && !e.evaluatedAt.isBefore(since))
                .count();

        Map<String, Object> last24h = new HashMap<>();
        last24h.put("apiCalls", apiCalls);
        last24h.put("apiFailures", apiFailures);
        last24h.put("gateEvents", gateEvents);
        last24h.put("alerts", alerts);
        last24h.put("passages", passages);
        last24h.put("evaluations", evaluations);

        Map<String, Object> socketStats = new HashMap<>();
        socketStats.put("clients", socketManager.clientCount());
        socketStats.putAll(socketManager.getStats());

        Map<String, Object> engineStats = new HashMap<>();
        engineStats.put("trackedTrains", engine.getTrains().size());
        engineStats.put("lastEvaluatedAt", engine.getLastEvaluatedAt());
        engineStats.put("seq", engine.getSeq());

        long memory = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();

        Map<String, Object> data = new HashMap<>();
        data.put("mode", mode);
        data.put("last24h", last24h);
        data.put("railRadar", railRadarClient.status());
        data.put("sockets", socketStats);
        data.put("engine", engineStats);
        data.put("memory", memory);

        return ResponseEntity.ok(Map.of("success", true, "data", data));
    }

    @GetMapping("/api/admin/api-logs")
    @RequireAdmin
    public ResponseEntity<Map<String, Object>> apiLogs(@RequestParam(defaultValue = "100") int limit,
                                                       @RequestParam(defaultValue = "EXTERNAL_API") String category) {
        int lim = Math.max(1, Math.min(500, limit));
        List<AuditLog> logs = inMemoryStore.getAuditLogs().stream()
                .filter(a -> Objects.equals(category, a.category))
                .sorted((a, b) -> {
                    if (a.createdAt == null && b.createdAt == null) return 0;
                    if (a.createdAt == null) return 1;
                    if (b.createdAt == null) return -1;
                    return b.createdAt.compareTo(a.createdAt);
                })
                .limit(lim)
                .toList();

        return ResponseEntity.ok(Map.of("success", true, "data", logs));
    }

    @GetMapping("/api/admin/scheduler")
    @RequireAdmin
    public ResponseEntity<Map<String, Object>> schedulerStatus() {
        return ResponseEntity.ok(Map.of("success", true, "data", scheduler.status()));
    }
}
