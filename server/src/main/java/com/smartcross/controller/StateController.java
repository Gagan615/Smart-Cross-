package com.smartcross.controller;

import com.smartcross.config.CorridorConfig;
import com.smartcross.engine.CorridorEngine;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.*;

@RestController
@RequestMapping("/api")
public class StateController {
    private final CorridorEngine engine;

    public StateController(CorridorEngine engine) {
        this.engine = engine;
    }

    @GetMapping("/state")
    public ResponseEntity<Map<String, Object>> getState() {
        return ResponseEntity.ok(Map.of("success", true, "data", engine.snapshot()));
    }

    @GetMapping("/corridor")
    public ResponseEntity<Map<String, Object>> getCorridor() {
        List<Map<String, Object>> crossings = CorridorConfig.CROSSINGS.stream()
                .map(c -> {
                    Map<String, Object> m = new HashMap<>();
                    m.put("number", c.number);
                    m.put("name", c.name);
                    m.put("coordinates", c.coordinates);
                    m.put("dms", c.dms);
                    m.put("group", c.group);
                    m.put("chainageMeters", c.chainage);
                    m.put("distanceFromTrackMeters", c.offTrackMeters);
                    return m;
                })
                .toList();

        List<Map<String, Object>> directions = CorridorConfig.DIRECTIONS.values().stream()
                .map(d -> {
                    List<Object> seq = new ArrayList<>();
                    seq.add(d.from);
                    for (var c : CorridorConfig.crossingOrder(d.key)) {
                        seq.add(c.number);
                    }
                    seq.add(d.to);
                    return Map.<String, Object>of(
                            "key", d.key,
                            "label", d.label,
                            "short", d.shortCode,
                            "sequence", seq
                    );
                })
                .toList();

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("stations", CorridorConfig.STATIONS);
        data.put("crossings", crossings);
        data.put("groups", CorridorConfig.GROUPS);
        data.put("directions", directions);
        data.put("geometry", CorridorConfig.geometryForClient());

        return ResponseEntity.ok(Map.of("success", true, "data", data));
    }
}
