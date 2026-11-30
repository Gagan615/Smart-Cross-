package com.smartcross.controller;

import com.smartcross.engine.CorridorEngine;
import com.smartcross.services.analytics.AnalyticsService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/analytics")
public class AnalyticsController {
    private final AnalyticsService analyticsService;
    private final CorridorEngine engine;

    public AnalyticsController(AnalyticsService analyticsService, CorridorEngine engine) {
        this.analyticsService = analyticsService;
        this.engine = engine;
    }

    @GetMapping("/summary")
    public ResponseEntity<Map<String, Object>> summary(@RequestParam(defaultValue = "7") int days,
                                                       @RequestParam(required = false) String mode) {
        int d = Math.max(1, Math.min(365, days));
        String m = (mode != null && !mode.isBlank()) ? mode : engine.getMode();
        return ResponseEntity.ok(Map.of("success", true, "data", analyticsService.summary(d, m)));
    }
}
