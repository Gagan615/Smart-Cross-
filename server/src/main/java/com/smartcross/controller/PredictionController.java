package com.smartcross.controller;

import com.smartcross.engine.CorridorEngine;
import com.smartcross.security.RequireAdmin;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/predictions")
public class PredictionController {
    private final CorridorEngine engine;

    public PredictionController(CorridorEngine engine) {
        this.engine = engine;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> list(@RequestParam(required = false) Integer phatak) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (var r : engine.getLastTrainResults().values()) {
            if (r.predictions == null) continue;
            for (var p : r.predictions) {
                if (phatak != null && p.phatakNumber != phatak) continue;
                if ("PASSED".equals(p.status) && p.cleared) continue;
                out.add(engine.predictionView(p));
            }
        }
        out.sort(Comparator.comparingInt(m -> (m.get("etaSeconds") != null ? (Integer) m.get("etaSeconds") : (int) 1e9)));

        Map<String, Object> data = new HashMap<>();
        data.put("mode", engine.getMode());
        data.put("calculatedAt", engine.getLastEvaluatedAt());
        data.put("predictions", out);

        return ResponseEntity.ok(Map.of("success", true, "data", data));
    }

    @PostMapping("/recalculate")
    @RequireAdmin
    public ResponseEntity<Map<String, Object>> recalculate() {
        engine.evaluate();
        return ResponseEntity.ok(Map.of("success", true, "data", engine.snapshot()));
    }
}
