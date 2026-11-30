package com.smartcross.controller;

import com.smartcross.railradar.LiveTrainService;
import com.smartcross.railradar.TrainScheduleService;
import com.smartcross.security.RequireAdmin;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/api/debug")
public class DebugController {
    private final LiveTrainService liveTrainService;
    private final TrainScheduleService scheduleService;

    public DebugController(LiveTrainService liveTrainService, TrainScheduleService scheduleService) {
        this.liveTrainService = liveTrainService;
        this.scheduleService = scheduleService;
    }

    @GetMapping("/railradar/{number}")
    @RequireAdmin
    public ResponseEntity<Map<String, Object>> railRadar(@PathVariable String number) {
        String n = number.trim();
        var schedule = scheduleService.getSchedule(n);
        var timing = schedule != null ? scheduleService.nearestCorridorTiming(schedule, Instant.now()) : null;

        com.smartcross.gis.PositionResolver.KmPosts kmPosts = timing != null ? new com.smartcross.gis.PositionResolver.KmPosts(timing.ptaKm, timing.dbnKm) : null;
        var result = liveTrainService.fetchLiveTrain(n, kmPosts, "DEBUG", false);
        return ResponseEntity.ok(Map.of("success", true, "data", Map.of(
                "trainNumber", n,
                "timing", timing != null ? timing : "",
                "result", result
        )));
    }
}
