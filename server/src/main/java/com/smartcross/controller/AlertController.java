package com.smartcross.controller;

import com.smartcross.engine.CorridorEngine;
import com.smartcross.model.Alert;
import com.smartcross.model.NotificationSubscription;
import com.smartcross.repository.InMemoryStore;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/alerts")
public class AlertController {
    private final CorridorEngine engine;
    private final InMemoryStore inMemoryStore;

    public AlertController(CorridorEngine engine, InMemoryStore inMemoryStore) {
        this.engine = engine;
        this.inMemoryStore = inMemoryStore;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> list(
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(required = false) String mode,
            @RequestParam(required = false) Integer phatak,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String since) {

        int lim = Math.max(1, Math.min(500, limit));
        String targetMode = (mode != null && !mode.isBlank()) ? mode : engine.getMode();
        Instant sinceInstant = null;
        if (since != null && !since.isBlank()) {
            try {
                sinceInstant = Instant.parse(since);
            } catch (Exception e) {
                throw new IllegalArgumentException("since must be an ISO date");
            }
        }

        final Instant filterSince = sinceInstant;
        List<Alert> alerts = inMemoryStore.getAlerts().stream()
                .filter(a -> Objects.equals(targetMode, a.mode))
                .filter(a -> phatak == null || (a.phatakNumbers != null && a.phatakNumbers.contains(phatak)))
                .filter(a -> type == null || Objects.equals(type, a.type))
                .filter(a -> filterSince == null || (a.createdAt != null && a.createdAt.isAfter(filterSince)))
                .sorted((a, b) -> {
                    if (a.createdAt == null && b.createdAt == null) return 0;
                    if (a.createdAt == null) return 1;
                    if (b.createdAt == null) return -1;
                    return b.createdAt.compareTo(a.createdAt);
                })
                .limit(lim)
                .toList();

        return ResponseEntity.ok(Map.of("success", true, "data", alerts));
    }

    @PostMapping("/subscribe")
    public ResponseEntity<Map<String, Object>> subscribe(@RequestBody Map<String, Object> body, HttpServletRequest req) {
        String clientId = (String) body.get("clientId");
        if (clientId == null || !clientId.matches("^[A-Za-z0-9_-]{8,64}$")) {
            throw new IllegalArgumentException("clientId must be 8-64 letters, digits, - or _");
        }

        @SuppressWarnings("unchecked")
        List<Object> phatakList = (List<Object>) body.get("phatakNumbers");
        List<Integer> phatakNumbers = new ArrayList<>();
        if (phatakList != null) {
            if (phatakList.size() > 50) {
                throw new IllegalArgumentException("phatakNumbers must be an array of integers <= 50");
            }
            for (Object o : phatakList) {
                if (o instanceof Number n) {
                    phatakNumbers.add(n.intValue());
                } else {
                    throw new IllegalArgumentException("phatakNumbers must contain only integers");
                }
            }
        }

        int warningMinutes = 10;
        if (body.get("warningMinutes") instanceof Number n) {
            warningMinutes = Math.max(1, Math.min(60, n.intValue()));
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> channelsMap = (Map<String, Object>) body.get("channels");
        boolean browser = true;
        boolean audio = true;
        if (channelsMap != null) {
            if (channelsMap.get("browser") instanceof Boolean b) browser = b;
            if (channelsMap.get("audio") instanceof Boolean b) audio = b;
        }

        String userAgent = req.getHeader("User-Agent");
        if (userAgent != null && userAgent.length() > 300) {
            userAgent = userAgent.substring(0, 300);
        }

        NotificationSubscription sub = new NotificationSubscription();
        sub.clientId = clientId;
        sub.phatakNumbers = phatakNumbers;
        sub.warningMinutes = warningMinutes;
        sub.channels = Map.of("browser", browser, "audio", audio);
        sub.userAgent = userAgent;
        sub.lastSeenAt = Instant.now();
        sub.createdAt = Instant.now();

        inMemoryStore.saveSubscription(sub);

        return ResponseEntity.ok(Map.of("success", true, "data", sub));
    }
}
