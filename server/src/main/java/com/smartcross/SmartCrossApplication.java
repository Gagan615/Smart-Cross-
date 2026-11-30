package com.smartcross;

import com.smartcross.config.Constants;
import com.smartcross.engine.CorridorEngine;
import com.smartcross.railradar.RailRadarClient;
import com.smartcross.services.scheduler.TrainPollingScheduler;
import com.smartcross.simulation.SimulationEngine;
import com.smartcross.websocket.SocketManager;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration;
import org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@SpringBootApplication(exclude = {
    MongoAutoConfiguration.class,
    MongoDataAutoConfiguration.class
})
@EnableScheduling
public class SmartCrossApplication implements CommandLineRunner {
    private static final Logger log = LoggerFactory.getLogger(SmartCrossApplication.class);

    @Value("${smartcross.data-mode:SIMULATION}")
    private String dataMode;

    private final CorridorEngine engine;
    private final TrainPollingScheduler scheduler;
    private final SimulationEngine simulation;
    private final SocketManager socketManager;
    private final RailRadarClient railRadarClient;

    public SmartCrossApplication(CorridorEngine engine,
                                 TrainPollingScheduler scheduler,
                                 SimulationEngine simulation,
                                 SocketManager socketManager,
                                 RailRadarClient railRadarClient) {
        this.engine = engine;
        this.scheduler = scheduler;
        this.simulation = simulation;
        this.socketManager = socketManager;
        this.railRadarClient = railRadarClient;
    }

    public static void main(String[] args) {
        loadDotEnv();
        SpringApplication.run(SmartCrossApplication.class, args);
    }

    private static void loadDotEnv() {
        List<Path> candidates = List.of(
            Paths.get(".env"),
            Paths.get("backend", ".env"),
            Paths.get("..", ".env"),
            Paths.get("backend", ".env.example")
        );
        for (Path p : candidates) {
            if (Files.exists(p)) {
                try {
                    List<String> lines = Files.readAllLines(p);
                    for (String line : lines) {
                        line = line.trim();
                        if (line.isEmpty() || line.startsWith("#")) continue;
                        int eq = line.indexOf('=');
                        if (eq > 0) {
                            String key = line.substring(0, eq).trim();
                            String val = line.substring(eq + 1).trim();
                            if ((val.startsWith("\"") && val.endsWith("\"")) || (val.startsWith("'") && val.endsWith("'"))) {
                                val = val.substring(1, val.length() - 1);
                            }
                            if (System.getProperty(key) == null && System.getenv(key) == null) {
                                System.setProperty(key, val);
                            }
                        }
                    }
                    log.info("Loaded environment configuration from: {}", p.toAbsolutePath());
                    break;
                } catch (Exception ignored) {}
            }
        }
    }

    @Override
    @Order(2)
    public void run(String... args) {
        log.info("Bootstrapping SmartCross Backend (Java)...");

        socketManager.setSnapshotProvider(engine::snapshot);

        engine.setFeedStatusProvider(() -> {
            var api = railRadarClient.status();
            Map<String, Object> rr = new HashMap<>();
            rr.put("configured", api.configured);
            rr.put("remainingQuota", api.remainingQuota);
            rr.put("monthlyQuota", api.monthlyQuota);
            rr.put("callsToday", api.callsToday);
            rr.put("dailyBudget", api.dailyBudget);
            rr.put("lastSuccessAt", api.lastSuccessAt);
            rr.put("lastError", api.lastError);
            rr.put("authFailed", api.authFailed);
            rr.put("cooldownUntil", api.cooldownUntil);

            var schedStatus = scheduler.status();
            Map<String, Object> map = new HashMap<>();
            map.put("railRadar", rr);
            map.put("schedulerRunning", schedStatus.get("running"));
            map.put("simulationRunning", simulation.isRunning());
            map.put("simulatedTrains", simulation.getTrains().size());
            return map;
        });

        boolean hasKey = railRadarClient.isConfigured();
        boolean wantLive = "LIVE".equalsIgnoreCase(dataMode) || ("AUTO".equalsIgnoreCase(dataMode) && hasKey);

        if (wantLive && !hasKey) {
            log.warn("DATA_MODE=LIVE requested, but RAILRADAR_API_KEY is missing. Starting in SIMULATION mode.");
        }

        String initialMode = (wantLive && hasKey) ? Constants.Mode.LIVE : Constants.Mode.SIMULATION;
        engine.setMode(initialMode, "system", "startup");
        engine.start();
        scheduler.start();

        log.info("SmartCross API ready | Mode: {} | RailRadar API: {}", initialMode, hasKey ? "configured" : "NOT configured (simulation only)");
    }

    @PreDestroy
    public void shutdown() {
        log.info("Shutting down SmartCross background tasks...");
        try { scheduler.stop(); } catch (Exception ignored) {}
        try { simulation.stop(); } catch (Exception ignored) {}
        try { engine.stop(); } catch (Exception ignored) {}
        try { socketManager.close(); } catch (Exception ignored) {}
        log.info("Shutdown complete.");
    }
}
