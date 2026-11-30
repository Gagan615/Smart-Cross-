package com.smartcross.controller;

import com.smartcross.config.CorridorConfig;
import com.smartcross.engine.CorridorEngine;
import com.smartcross.gis.DistanceCalculator;
import com.smartcross.model.Alert;
import com.smartcross.model.GateEvent;
import com.smartcross.model.Phatak;
import com.smartcross.repository.InMemoryStore;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

@RestController
@RequestMapping("/api/phataks")
public class PhatakController {
    private final CorridorEngine engine;
    private final InMemoryStore inMemoryStore;

    public PhatakController(CorridorEngine engine, InMemoryStore inMemoryStore) {
        this.engine = engine;
        this.inMemoryStore = inMemoryStore;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> list() {
        List<Map<String, Object>> list = CorridorConfig.CROSSINGS.stream()
                .map(engine::crossingView)
                .toList();
        return ResponseEntity.ok(Map.of("success", true, "data", list));
    }

    @GetMapping("/nearby")
    public ResponseEntity<Map<String, Object>> nearby(@RequestParam double lat,
                                                      @RequestParam double lon,
                                                      @RequestParam(defaultValue = "5000") double radius) {
        if (lat < -90 || lat > 90 || lon < -180 || lon > 180) {
            throw new IllegalArgumentException("Invalid lat/lon coordinates");
        }
        double[] userCoords = new double[]{lon, lat};
        List<Map<String, Object>> result = CorridorConfig.CROSSINGS.stream()
                .map(c -> {
                    long dist = Math.round(DistanceCalculator.haversineDistance(userCoords, new double[]{c.lon, c.lat}));
                    Map<String, Object> view = new HashMap<>(engine.crossingView(c));
                    view.put("distanceMeters", dist);
                    return view;
                })
                .filter(m -> ((Long) m.get("distanceMeters")) <= radius)
                .sorted(Comparator.comparingLong(m -> (Long) m.get("distanceMeters")))
                .toList();

        return ResponseEntity.ok(Map.of("success", true, "data", result));
    }

    @GetMapping("/{number}")
    public ResponseEntity<Map<String, Object>> detail(@PathVariable int number) {
        CorridorConfig.Crossing c = CorridorConfig.getCrossing(number);
        if (c == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Phatak " + number + " is not monitored");
        }

        String mode = engine.getMode();
        List<GateEvent> events = inMemoryStore.getGateEvents().stream()
                .filter(g -> Objects.equals(mode, g.mode) && g.phatakNumber == number && g.timestamp != null)
                .sorted((a, b) -> b.timestamp.compareTo(a.timestamp))
                .limit(30)
                .toList();

        List<Alert> alerts = inMemoryStore.getAlerts().stream()
                .filter(a -> Objects.equals(mode, a.mode) && a.phatakNumbers != null && a.phatakNumbers.contains(number) && a.createdAt != null)
                .sorted((a, b) -> b.createdAt.compareTo(a.createdAt))
                .limit(20)
                .toList();

        var group = CorridorConfig.GROUPS.stream()
                .filter(g -> g.crossings.contains(number))
                .findFirst()
                .orElse(null);

        List<Map<String, Object>> neighbours = new ArrayList<>();
        if (group != null) {
            for (int n : group.crossings) {
                if (n != number) {
                    var sm = engine.getGsm().get(n);
                    neighbours.add(Map.of("number", n, "state", sm != null ? sm.state : "UNKNOWN"));
                }
            }
        }

        List<Map<String, Object>> advisories = engine.getAdvisories().stream()
                .filter(a -> a.sequence != null && a.sequence.contains(number))
                .map(a -> {
                    Map<String, Object> m = new HashMap<>();
                    m.put("groupId", a.groupId);
                    m.put("groupName", a.groupName);
                    m.put("trainNumber", a.trainNumber);
                    m.put("direction", a.direction);
                    m.put("sequence", a.sequence);
                    m.put("windowStart", a.windowStart);
                    m.put("windowEnd", a.windowEnd);
                    m.put("predictedWindowsOverlap", a.predictedWindowsOverlap);
                    m.put("confidence", a.confidence);
                    m.put("message", a.message);
                    m.put("mode", a.mode);
                    return m;
                })
                .toList();

        Map<String, Object> data = new HashMap<>(engine.crossingView(c));
        data.put("dms", c.dms);
        data.put("distanceFromTrackMeters", c.offTrackMeters);
        data.put("groupInfo", group);
        data.put("neighbours", neighbours);
        data.put("advisories", advisories);
        data.put("recentGateEvents", events);
        data.put("recentAlerts", alerts);

        return ResponseEntity.ok(Map.of("success", true, "data", data));
    }
}
