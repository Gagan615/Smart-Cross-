package com.smartcross.controller;

import com.smartcross.config.Constants;
import com.smartcross.engine.CorridorEngine;
import com.smartcross.railradar.RailRadarClient;
import com.smartcross.security.RequireAdmin;
import com.smartcross.simulation.SimulationEngine;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/simulation")
public class SimulationController {
    private final SimulationEngine simulation;
    private final CorridorEngine engine;
    private final RailRadarClient railRadarClient;

    public SimulationController(SimulationEngine simulation, CorridorEngine engine, RailRadarClient railRadarClient) {
        this.simulation = simulation;
        this.engine = engine;
        this.railRadarClient = railRadarClient;
    }

    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> status() {
        return ResponseEntity.ok(Map.of("success", true, "data", simulation.status()));
    }

    @PostMapping("/addTrain")
    @RequireAdmin
    public ResponseEntity<Map<String, Object>> addTrainPost(@RequestBody Map<String, Object> body) {
        return addTrain(body);
    }

    @PostMapping("/trains")
    @RequireAdmin
    public ResponseEntity<Map<String, Object>> addTrain(@RequestBody Map<String, Object> body) {
        var train = simulation.addTrain(body);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("success", true, "data", Map.of("train", train, "status", simulation.status())));
    }

    @PatchMapping("/trains/{id}")
    @RequireAdmin
    public ResponseEntity<Map<String, Object>> updateTrain(@PathVariable String id, @RequestBody Map<String, Object> body) {
        var train = simulation.updateTrain(id, body);
        return ResponseEntity.ok(Map.of("success", true, "data", Map.of("train", train, "status", simulation.status())));
    }

    @DeleteMapping("/trains/{id}")
    @RequireAdmin
    public ResponseEntity<Map<String, Object>> removeTrain(@PathVariable String id) {
        simulation.removeTrain(id);
        return ResponseEntity.ok(Map.of("success", true, "data", simulation.status()));
    }

    @PostMapping("/scenarios/{name}")
    @RequireAdmin
    public ResponseEntity<Map<String, Object>> scenario(@PathVariable String name) {
        var data = simulation.startScenario(name);
        return ResponseEntity.ok(Map.of("success", true, "data", Map.of("scenario", data, "status", simulation.status())));
    }

    @PostMapping("/start")
    @RequireAdmin
    public ResponseEntity<Map<String, Object>> start(@RequestBody(required = false) Map<String, Object> body) {
        if (body != null && body.containsKey("scenario")) {
            return scenario((String) body.get("scenario"));
        }
        if (body != null && body.containsKey("trains")) {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> trains = (List<Map<String, Object>>) body.get("trains");
            if (trains != null && !trains.isEmpty()) {
                simulation.reset();
                for (var spec : trains) {
                    simulation.addTrain(spec);
                }
                return ResponseEntity.ok(Map.of("success", true, "data", simulation.status()));
            }
        }
        throw new IllegalArgumentException("Provide scenario or a non-empty trains array");
    }

    @PostMapping("/pause")
    @RequireAdmin
    public ResponseEntity<Map<String, Object>> pause() {
        simulation.stop();
        return ResponseEntity.ok(Map.of("success", true, "data", simulation.status()));
    }

    @PostMapping("/resume")
    @RequireAdmin
    public ResponseEntity<Map<String, Object>> resume() {
        simulation.resume();
        return ResponseEntity.ok(Map.of("success", true, "data", simulation.status()));
    }

    @PostMapping("/reset")
    @RequireAdmin
    public ResponseEntity<Map<String, Object>> reset() {
        simulation.reset();
        return ResponseEntity.ok(Map.of("success", true, "data", simulation.status()));
    }

    @PostMapping("/stop")
    @RequireAdmin
    public ResponseEntity<Map<String, Object>> stop() {
        simulation.reset();
        if (railRadarClient.isConfigured() && !Constants.Mode.LIVE.equals(engine.getMode())) {
            engine.setMode(Constants.Mode.LIVE, "admin", "Simulation stopped");
        }
        return ResponseEntity.ok(Map.of("success", true, "data", simulation.status()));
    }
}
