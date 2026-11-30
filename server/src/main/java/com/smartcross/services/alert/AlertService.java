package com.smartcross.services.alert;

import com.smartcross.config.Constants;
import com.smartcross.config.CorridorConfig;
import com.smartcross.gate.GateStateMachine;
import com.smartcross.gate.GroupedClosureDetector;
import com.smartcross.model.Alert;
import com.smartcross.prediction.FallbackPredictor;
import com.smartcross.repository.InMemoryStore;
import com.smartcross.util.TimeUtil;
import com.smartcross.websocket.SocketManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class AlertService {
    private static final Logger log = LoggerFactory.getLogger(AlertService.class);
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm").withZone(TimeUtil.ZONE_IST);

    private final InMemoryStore inMemoryStore;
    private final SocketManager socketManager;
    private final Map<String, Long> recent = new ConcurrentHashMap<>();

    public AlertService(InMemoryStore inMemoryStore, @Lazy SocketManager socketManager) {
        this.inMemoryStore = inMemoryStore;
        this.socketManager = socketManager;
    }

    private static String fmtTime(Instant d) {
        if (d == null) return "—";
        return TIME_FMT.format(d);
    }

    public boolean isDuplicate(String key, int cooldownSeconds) {
        long nowMs = System.currentTimeMillis();
        Long at = recent.get(key);
        if (at != null && nowMs - at < cooldownSeconds * 1000L) {
            return true;
        }
        recent.put(key, nowMs);
        if (recent.size() > 2000) {
            recent.entrySet().removeIf(entry -> nowMs - entry.getValue() > 86400000L);
        }
        return false;
    }

    public void clearMode(String mode) {
        recent.entrySet().removeIf(entry -> entry.getKey().startsWith(mode + ":"));
    }

    public Alert create(Alert doc) {
        if (doc.createdAt == null) {
            doc.createdAt = Instant.now();
        }
        if (doc.id == null || doc.id.isBlank()) {
            doc.id = (doc.dedupeKey != null ? doc.dedupeKey : "alert") + ":" + System.currentTimeMillis();
        }
        try {
            inMemoryStore.saveAlert(doc);
        } catch (Exception e) {
            log.warn("Could not store alert: {}", e.getMessage());
        }

        if (socketManager != null) {
            socketManager.emit(Constants.SocketEvents.ALERT_NEW, doc);
        }
        return doc;
    }

    public Alert onTransition(GateStateMachine.Transition tr, String mode,
                              FallbackPredictor.SingleCrossingPrediction controlling,
                              int cooldownSeconds) {
        var c = CorridorConfig.getCrossing(tr.phatakNumber);
        String name = c != null ? "Phatak " + c.number + " (" + c.name + ")" : "Phatak " + tr.phatakNumber;
        String train = tr.trainNumber != null ? "Train " + tr.trainNumber : "A train";
        String basis = tr.source != null ? " Basis: " + tr.source.replace('_', ' ').toLowerCase() + ", " +
                (tr.confidence != null ? tr.confidence.toLowerCase() : "") + " confidence." : "";

        String severity;
        String title;
        String message;

        Instant predArrival = controlling != null ? controlling.predictedArrival : null;
        Instant predClosure = controlling != null ? controlling.predictedClosureStart : null;
        Instant predReopen = controlling != null ? controlling.predictedReopen : null;

        switch (tr.newStatus) {
            case "CLOSING_SOON":
                severity = Constants.AlertSeverity.WARNING;
                title = name + " expected to close soon";
                message = train + " expected at " + fmtTime(predArrival) + "; closure predicted from ~" + fmtTime(predClosure) + "." + basis;
                break;
            case "CLOSED":
                severity = Constants.AlertSeverity.CRITICAL;
                title = name + " predicted closed";
                message = tr.reason + ". Estimated reopening ~" + fmtTime(predReopen) + "." + basis;
                break;
            case "OPENING_SOON":
                severity = Constants.AlertSeverity.INFO;
                title = name + " expected to reopen soon";
                message = tr.reason + ". Estimated reopening ~" + fmtTime(predReopen) + ".";
                break;
            case "OPEN":
                if ("UNKNOWN".equals(tr.previousStatus)) return null;
                severity = Constants.AlertSeverity.SUCCESS;
                title = name + " predicted open";
                message = "CLOSING_SOON".equals(tr.previousStatus) ? "Closure no longer expected soon. " + tr.reason + "." : tr.reason + ".";
                break;
            case "UNKNOWN":
                severity = Constants.AlertSeverity.WARNING;
                title = name + ": prediction unavailable";
                message = tr.reason + ". Status cannot be predicted reliably.";
                break;
            default:
                return null;
        }

        String dedupeKey = mode + ":gate:" + tr.phatakNumber + ":" + tr.newStatus + ":" + (tr.trainNumber != null ? tr.trainNumber : "-");
        if (isDuplicate(dedupeKey, cooldownSeconds)) return null;

        Alert alert = new Alert();
        alert.mode = mode;
        alert.type = Constants.AlertType.GATE_STATUS_CHANGE;
        alert.severity = severity;
        alert.phatakNumbers = List.of(tr.phatakNumber);
        alert.trainNumber = tr.trainNumber;
        alert.status = tr.newStatus;
        alert.title = title;
        alert.message = message;
        alert.dedupeKey = dedupeKey;
        alert.meta = new HashMap<>();
        alert.meta.put("previousStatus", tr.previousStatus);
        alert.meta.put("source", tr.source);
        alert.meta.put("confidence", tr.confidence);

        return create(alert);
    }

    public Alert onGroupedAdvisory(GroupedClosureDetector.GroupedAdvisory adv, int cooldownSeconds) {
        String dedupeKey = adv.mode + ":group:" + adv.groupId + ":" + adv.trainNumber;
        if (isDuplicate(dedupeKey, cooldownSeconds)) return null;

        var dir = adv.direction != null ? CorridorConfig.DIRECTIONS.get(adv.direction) : null;
        String dirLabel = dir != null ? " (" + dir.label + ")" : "";

        Alert alert = new Alert();
        alert.mode = adv.mode;
        alert.type = Constants.AlertType.GROUPED_CLOSURE;
        alert.severity = Constants.AlertSeverity.WARNING;
        alert.phatakNumbers = adv.sequence;
        alert.trainNumber = adv.trainNumber;
        alert.status = null;
        alert.title = adv.groupName + ": combined closure expected";
        alert.message = adv.message + " Window ~" + fmtTime(adv.windowStart) + "–" + fmtTime(adv.windowEnd) + dirLabel + ".";
        alert.dedupeKey = dedupeKey;
        alert.meta = new HashMap<>();
        alert.meta.put("groupId", adv.groupId);
        alert.meta.put("sequence", adv.sequence);
        alert.meta.put("confidence", adv.confidence);
        alert.meta.put("overlap", adv.predictedWindowsOverlap);

        return create(alert);
    }

    public Alert systemWarning(String mode, String code, String title, String message, String severity, int cooldownSeconds) {
        String dedupeKey = mode + ":system:" + code;
        if (isDuplicate(dedupeKey, cooldownSeconds)) return null;

        Alert alert = new Alert();
        alert.mode = mode;
        alert.type = Constants.AlertType.SYSTEM_WARNING;
        alert.severity = severity != null ? severity : Constants.AlertSeverity.WARNING;
        alert.phatakNumbers = List.of();
        alert.title = title;
        alert.message = message;
        alert.dedupeKey = dedupeKey;
        alert.meta = Map.of("code", code);

        return create(alert);
    }
}
