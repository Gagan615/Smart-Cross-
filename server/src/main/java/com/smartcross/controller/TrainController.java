package com.smartcross.controller;

import com.smartcross.config.Constants;
import com.smartcross.engine.CorridorEngine;
import com.smartcross.model.Train;
import com.smartcross.model.TrainLiveSnapshot;
import com.smartcross.railradar.TrainScheduleService;
import com.smartcross.repository.InMemoryStore;
import com.smartcross.security.RequireAdmin;
import com.smartcross.services.scheduler.TrainPollingScheduler;
import com.smartcross.settings.SettingsService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/trains")
public class TrainController {
    private final CorridorEngine engine;
    private final TrainPollingScheduler scheduler;
    private final TrainScheduleService scheduleService;
    private final SettingsService settingsService;
    private final InMemoryStore inMemoryStore;

    public TrainController(CorridorEngine engine,
                           TrainPollingScheduler scheduler,
                           TrainScheduleService scheduleService,
                           SettingsService settingsService,
                           InMemoryStore inMemoryStore) {
        this.engine = engine;
        this.scheduler = scheduler;
        this.scheduleService = scheduleService;
        this.settingsService = settingsService;
        this.inMemoryStore = inMemoryStore;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> list() {
        List<Map<String, Object>> tracked = engine.getTrains().values().stream()
                .map(engine::trainView)
                .toList();

        List<Map<String, Object>> monitored = new ArrayList<>();
        if (Constants.Mode.LIVE.equals(engine.getMode())) {
            Instant now = Instant.now();
            for (String n : settingsService.getMonitoredTrains()) {
                var s = scheduleService.getSchedule(n);
                var timing = s != null ? scheduleService.nearestCorridorTiming(s, now) : null;
                Map<String, Object> m = new HashMap<>();
                m.put("trainNumber", n);
                m.put("trainName", s != null ? s.trainName : "");
                m.put("direction", timing != null ? timing.direction : (s != null && s.corridorDirection != null ? s.corridorDirection : "UNKNOWN"));
                m.put("scheduledEntry", timing != null ? timing.entryTime : null);
                m.put("scheduledExit", timing != null ? timing.exitTime : null);
                m.put("scheduleSource", s != null ? s.source : null);
                m.put("scheduleVerified", s != null && Boolean.TRUE.equals(s.verified));
                m.put("tracked", engine.getTrains().containsKey(n));
                monitored.add(m);
            }
        }

        Map<String, Object> data = Map.of(
                "mode", engine.getMode(),
                "tracked", tracked,
                "monitored", monitored
        );
        return ResponseEntity.ok(Map.of("success", true, "data", data));
    }

    @GetMapping("/{number}")
    public ResponseEntity<Map<String, Object>> detail(@PathVariable String number) {
        String n = number.trim();
        var t = engine.getTrains().get(n);
        boolean isSim = n.startsWith("SIM-");
        var schedule = isSim ? null : scheduleService.getSchedule(n);

        if (t == null && schedule == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Train " + n + " is not known");
        }

        Train doc = isSim ? null : inMemoryStore.findTrainByNumber(n);
        List<TrainLiveSnapshot> snapshots = isSim ? List.of() : inMemoryStore.findTrainLiveSnapshots(n, 20);

        var r = engine.getLastTrainResults().get(n);
        List<Map<String, Object>> predictions = new ArrayList<>();
        if (r != null && r.predictions != null) {
            for (var p : r.predictions) {
                predictions.add(engine.predictionView(p));
            }
        }

        Map<String, Object> schedMap = null;
        if (schedule != null) {
            schedMap = new HashMap<>();
            schedMap.put("trainName", schedule.trainName);
            schedMap.put("runningDays", schedule.runningDays);
            schedMap.put("source", schedule.source);
            schedMap.put("verified", Boolean.TRUE.equals(schedule.verified));
            schedMap.put("direction", schedule.corridorDirection);
            schedMap.put("stops", schedule.stops);
        }

        Map<String, Object> lastKnown = null;
        if (doc != null) {
            lastKnown = new HashMap<>();
            lastKnown.put("observedAt", doc.lastObservedAt);
            lastKnown.put("speedKmh", doc.speedKmh);
            lastKnown.put("delayMinutes", doc.delayMinutes);
            lastKnown.put("currentStation", doc.currentStation);
            lastKnown.put("lastPolledAt", doc.lastPolledAt);
            lastKnown.put("lastPollError", doc.lastPollError);
        }

        List<Map<String, Object>> recentObservations = snapshots.stream()
                .map(s -> {
                    Map<String, Object> m = new HashMap<>();
                    m.put("observedAt", s.observedAt);
                    m.put("chainageMeters", s.chainageMeters);
                    m.put("positionMethod", s.positionMethod);
                    m.put("speedKmh", s.speedKmh);
                    m.put("delayMinutes", s.delayMinutes);
                    m.put("currentStation", s.currentStation);
                    return m;
                })
                .toList();

        var schedulerStatus = scheduler.status();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> plans = (List<Map<String, Object>>) schedulerStatus.get("plans");
        Map<String, Object> plan = (plans != null) ? plans.stream()
                .filter(p -> Objects.equals(n, p.get("trainNumber")))
                .findFirst()
                .orElse(null) : null;

        Map<String, Object> data = new HashMap<>();
        data.put("train", t != null ? engine.trainView(t) : null);
        data.put("predictions", predictions);
        data.put("schedule", schedMap);
        data.put("lastKnown", lastKnown);
        data.put("recentObservations", recentObservations);
        data.put("pollingPlan", plan);

        return ResponseEntity.ok(Map.of("success", true, "data", data));
    }

    @PostMapping("/{number}/refresh")
    @RequireAdmin
    public ResponseEntity<Map<String, Object>> refresh(@PathVariable String number) {
        String n = number.trim();
        if (!Constants.Mode.LIVE.equals(engine.getMode())) {
            throw new IllegalArgumentException("Manual refresh is only available in LIVE mode");
        }
        var plan = scheduler.refreshNow(n);
        Map<String, Object> data = new HashMap<>();
        data.put("trainNumber", n);
        data.put("result", plan.lastResult);
        data.put("ingest", plan.lastIngest);
        return ResponseEntity.ok(Map.of("success", true, "data", data));
    }
}
