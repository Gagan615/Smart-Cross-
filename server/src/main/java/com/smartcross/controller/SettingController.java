package com.smartcross.controller;

import com.smartcross.engine.CorridorEngine;
import com.smartcross.security.RequireAdmin;
import com.smartcross.settings.SettingsService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/settings")
public class SettingController {
    private final SettingsService settingsService;
    private final CorridorEngine engine;

    public SettingController(SettingsService settingsService, CorridorEngine engine) {
        this.settingsService = settingsService;
        this.engine = engine;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> get() {
        return ResponseEntity.ok(Map.of("success", true, "data", settingsService.describe()));
    }

    @PutMapping
    @RequireAdmin
    public ResponseEntity<Map<String, Object>> update(@RequestBody Map<String, Object> body) {
        String key = (String) body.get("key");
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("key is required");
        }
        Object value = body.get("value");
        var updated = settingsService.update(key, value, "admin");
        engine.evaluate();
        return ResponseEntity.ok(Map.of("success", true, "data", updated));
    }

    @DeleteMapping("/{key}")
    @RequireAdmin
    public ResponseEntity<Map<String, Object>> reset(@PathVariable String key) {
        var reset = settingsService.reset(key, "admin");
        engine.evaluate();
        return ResponseEntity.ok(Map.of("success", true, "data", reset));
    }
}
