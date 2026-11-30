package com.smartcross.services.analytics;

import com.smartcross.model.*;
import com.smartcross.repository.InMemoryStore;
import com.smartcross.util.TimeUtil;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class AnalyticsService {
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(TimeUtil.ZONE_IST);

    private final InMemoryStore inMemoryStore;

    public AnalyticsService(InMemoryStore inMemoryStore) {
        this.inMemoryStore = inMemoryStore;
    }

    public Map<String, Object> summary(int days, String mode) {
        Instant now = Instant.now();
        Instant since = now.minusSeconds((long) days * 86400L);

        // Fetch collections from inMemoryStore filtered by mode and since
        List<HistoricalTrainObservation> obs = inMemoryStore.getHistoricalObservations().stream()
                .filter(o -> Objects.equals(mode, o.mode) && o.observedArrival != null && !o.observedArrival.isBefore(since))
                .toList();

        List<GateEvent> gates = inMemoryStore.getGateEvents().stream()
                .filter(g -> Objects.equals(mode, g.mode) && g.timestamp != null && !g.timestamp.isBefore(since))
                .toList();

        List<PredictionEvaluation> evals = inMemoryStore.getPredictionEvaluations().stream()
                .filter(e -> Objects.equals(mode, e.mode) && e.evaluatedAt != null && !e.evaluatedAt.isBefore(since))
                .toList();

        List<Prediction> preds = inMemoryStore.getPredictions().stream()
                .filter(p -> Objects.equals(mode, p.mode) && p.recordedAt != null && !p.recordedAt.isBefore(since))
                .toList();

        List<AuditLog> apiLogs = inMemoryStore.getAuditLogs().stream()
                .filter(a -> "EXTERNAL_API".equals(a.category) && a.createdAt != null && !a.createdAt.isBefore(since))
                .toList();

        // 1. Train Frequency by Day: distinct trains per day
        Map<String, Set<String>> trainsPerDay = new TreeMap<>();
        for (var o : obs) {
            String day = DATE_FMT.format(o.observedArrival);
            trainsPerDay.computeIfAbsent(day, k -> new HashSet<>()).add(o.trainNumber);
        }
        List<Map<String, Object>> frequencyByDay = trainsPerDay.entrySet().stream()
                .map(e -> Map.<String, Object>of("day", e.getKey(), "trains", e.getValue().size()))
                .toList();

        // Train Frequency by Hour: passages per (hour, phatak)
        Map<String, Long> passagesByHourPhatak = new HashMap<>();
        for (var o : obs) {
            int hour = ZonedDateTime.ofInstant(o.observedArrival, TimeUtil.ZONE_IST).getHour();
            String key = hour + ":" + o.phatakNumber;
            passagesByHourPhatak.put(key, passagesByHourPhatak.getOrDefault(key, 0L) + 1);
        }
        List<Map<String, Object>> frequencyByHour = passagesByHourPhatak.entrySet().stream()
                .map(e -> {
                    String[] parts = e.getKey().split(":");
                    int hour = Integer.parseInt(parts[0]);
                    int phatak = Integer.parseInt(parts[1]);
                    return Map.<String, Object>of("hour", hour, "phatakNumber", phatak, "passages", e.getValue().intValue());
                })
                .sorted(Comparator.comparingInt(m -> (Integer) m.get("hour")))
                .toList();

        // 2. Average Speed by Train
        Map<String, List<HistoricalTrainObservation>> byTrain = obs.stream()
                .filter(o -> o.speedKmh != null)
                .collect(Collectors.groupingBy(o -> o.trainNumber));
        List<Map<String, Object>> speedByTrain = byTrain.entrySet().stream()
                .map(e -> {
                    double avgSpeed = e.getValue().stream().mapToDouble(o -> o.speedKmh).average().orElse(0.0);
                    int passages = e.getValue().size();
                    OptionalDouble avgDelay = e.getValue().stream()
                            .filter(o -> o.delayMinutes != null)
                            .mapToDouble(o -> o.delayMinutes)
                            .average();
                    Map<String, Object> row = new HashMap<>();
                    row.put("trainNumber", e.getKey());
                    row.put("avgSpeedKmh", Math.round(avgSpeed));
                    row.put("passages", passages);
                    row.put("avgDelayMinutes", avgDelay.isPresent() ? Math.round(avgDelay.getAsDouble() * 10.0) / 10.0 : null);
                    return row;
                })
                .sorted((a, b) -> Integer.compare((Integer) b.get("passages"), (Integer) a.get("passages")))
                .limit(30)
                .toList();

        // 3. Waiting Time
        // Estimated closure seconds
        Map<Integer, List<HistoricalTrainObservation>> closureByPhatak = obs.stream()
                .filter(o -> o.estimatedClosureSeconds != null)
                .collect(Collectors.groupingBy(o -> o.phatakNumber));
        List<Map<String, Object>> closureEstimates = closureByPhatak.entrySet().stream()
                .map(e -> {
                    double avg = e.getValue().stream().mapToDouble(o -> o.estimatedClosureSeconds).average().orElse(0.0);
                    return Map.<String, Object>of("phatakNumber", e.getKey(), "avgSeconds", Math.round(avg), "samples", e.getValue().size());
                })
                .sorted(Comparator.comparingInt(m -> (Integer) m.get("phatakNumber")))
                .toList();

        // Predicted closed durations: previousStateDurationSeconds when previousStatus == CLOSED
        Map<Integer, List<GateEvent>> closedDurationsByPhatak = gates.stream()
                .filter(g -> "CLOSED".equals(g.previousStatus) && g.previousStateDurationSeconds != null &&
                        g.previousStateDurationSeconds > 0 && g.previousStateDurationSeconds < 3600)
                .collect(Collectors.groupingBy(g -> g.phatakNumber));
        List<Map<String, Object>> predictedClosedDurations = closedDurationsByPhatak.entrySet().stream()
                .map(e -> {
                    double avg = e.getValue().stream().mapToDouble(g -> g.previousStateDurationSeconds).average().orElse(0.0);
                    return Map.<String, Object>of("phatakNumber", e.getKey(), "avgSeconds", Math.round(avg), "samples", e.getValue().size());
                })
                .sorted(Comparator.comparingInt(m -> (Integer) m.get("phatakNumber")))
                .toList();

        // 4. Closure Patterns: count of CLOSED newStatus by hour of day
        Map<String, Long> closuresByHourMap = new HashMap<>();
        for (var g : gates) {
            if ("CLOSED".equals(g.newStatus)) {
                int hour = ZonedDateTime.ofInstant(g.timestamp, TimeUtil.ZONE_IST).getHour();
                String key = hour + ":" + g.phatakNumber;
                closuresByHourMap.put(key, closuresByHourMap.getOrDefault(key, 0L) + 1);
            }
        }
        List<Map<String, Object>> closuresByHour = closuresByHourMap.entrySet().stream()
                .map(e -> {
                    String[] parts = e.getKey().split(":");
                    int hour = Integer.parseInt(parts[0]);
                    int phatak = Integer.parseInt(parts[1]);
                    return Map.<String, Object>of("hour", hour, "phatakNumber", phatak, "closures", e.getValue().intValue());
                })
                .sorted(Comparator.comparingInt(m -> (Integer) m.get("hour")))
                .toList();

        // 5. Prediction Accuracy
        // byHorizon
        Map<Integer, List<PredictionEvaluation>> evalsByHorizon = evals.stream()
                .collect(Collectors.groupingBy(e -> e.horizonMinutes));
        List<Map<String, Object>> errorByHorizon = evalsByHorizon.entrySet().stream()
                .map(e -> {
                    double mae = e.getValue().stream().mapToDouble(pe -> pe.absoluteErrorSeconds).average().orElse(0.0);
                    double bias = e.getValue().stream().mapToDouble(pe -> pe.errorSeconds).average().orElse(0.0);
                    return Map.<String, Object>of(
                            "horizonMinutes", e.getKey(),
                            "maeSeconds", Math.round(mae),
                            "biasSeconds", Math.round(bias),
                            "samples", e.getValue().size()
                    );
                })
                .sorted((a, b) -> Integer.compare((Integer) b.get("horizonMinutes"), (Integer) a.get("horizonMinutes")))
                .toList();

        // bySource
        Map<String, List<PredictionEvaluation>> evalsBySource = evals.stream()
                .filter(e -> e.source != null)
                .collect(Collectors.groupingBy(e -> e.source));
        List<Map<String, Object>> errorBySource = evalsBySource.entrySet().stream()
                .map(e -> {
                    double mae = e.getValue().stream().mapToDouble(pe -> pe.absoluteErrorSeconds).average().orElse(0.0);
                    return Map.<String, Object>of(
                            "source", e.getKey(),
                            "maeSeconds", Math.round(mae),
                            "samples", e.getValue().size()
                    );
                })
                .sorted((a, b) -> Integer.compare((Integer) b.get("samples"), (Integer) a.get("samples")))
                .toList();

        // recent 50
        List<Map<String, Object>> recentEvaluations = evals.stream()
                .sorted((a, b) -> b.evaluatedAt.compareTo(a.evaluatedAt))
                .limit(50)
                .map(e -> {
                    Map<String, Object> map = new HashMap<>();
                    map.put("trainNumber", e.trainNumber);
                    map.put("phatakNumber", e.phatakNumber);
                    map.put("horizonMinutes", e.horizonMinutes);
                    map.put("source", e.source);
                    map.put("predictedArrival", e.predictedArrival);
                    map.put("observedArrival", e.observedArrival);
                    map.put("errorSeconds", e.errorSeconds);
                    return map;
                })
                .toList();

        // 6. Source Distribution
        Map<String, Long> predSourceCounts = preds.stream()
                .filter(p -> p.source != null)
                .collect(Collectors.groupingBy(p -> p.source, Collectors.counting()));
        List<Map<String, Object>> sourceDistributionList = predSourceCounts.entrySet().stream()
                .map(e -> Map.<String, Object>of("source", e.getKey(), "count", e.getValue().intValue()))
                .sorted((a, b) -> Integer.compare((Integer) b.get("count"), (Integer) a.get("count")))
                .toList();

        Map<String, Long> gateSourceCounts = gates.stream()
                .filter(g -> g.source != null)
                .collect(Collectors.groupingBy(g -> g.source, Collectors.counting()));
        List<Map<String, Object>> gateSourceDistributionList = gateSourceCounts.entrySet().stream()
                .map(e -> Map.<String, Object>of("source", e.getKey(), "count", e.getValue().intValue()))
                .sorted((a, b) -> Integer.compare((Integer) b.get("count"), (Integer) a.get("count")))
                .toList();

        // 7. API Usage
        Map<String, List<AuditLog>> apiByDayMap = apiLogs.stream()
                .collect(Collectors.groupingBy(a -> DATE_FMT.format(a.createdAt)));
        List<Map<String, Object>> apiByDay = apiByDayMap.entrySet().stream()
                .map(e -> {
                    int calls = e.getValue().size();
                    int failures = (int) e.getValue().stream().filter(a -> !a.success).count();
                    return Map.<String, Object>of("day", e.getKey(), "calls", calls, "failures", failures);
                })
                .sorted(Comparator.comparing(m -> (String) m.get("day")))
                .toList();

        Map<String, Long> apiByStatusMap = new HashMap<>();
        for (var a : apiLogs) {
            String key = (a.httpStatus != null ? a.httpStatus : "-") + ":" + (a.errorCode != null ? a.errorCode : "-");
            apiByStatusMap.put(key, apiByStatusMap.getOrDefault(key, 0L) + 1);
        }
        List<Map<String, Object>> apiByStatus = apiByStatusMap.entrySet().stream()
                .map(e -> {
                    String[] parts = e.getKey().split(":", 2);
                    Integer status = "-".equals(parts[0]) ? null : Integer.parseInt(parts[0]);
                    String error = "-".equals(parts[1]) ? null : parts[1];
                    Map<String, Object> map = new HashMap<>();
                    map.put("httpStatus", status);
                    map.put("errorCode", error);
                    map.put("calls", e.getValue().intValue());
                    return map;
                })
                .sorted((a, b) -> Integer.compare((Integer) b.get("calls"), (Integer) a.get("calls")))
                .toList();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("mode", mode);
        result.put("days", days);
        result.put("since", since);
        result.put("generatedAt", now);
        result.put("timezoneOffsetMinutes", TimeUtil.IST_OFFSET_MS / 60000L);

        result.put("trainFrequency", Map.of(
                "dataKind", "RECORDED",
                "description", "Distinct trains observed passing at least one crossing per day",
                "byDay", frequencyByDay,
                "byHour", frequencyByHour
        ));

        result.put("averageSpeed", Map.of(
                "dataKind", "RECORDED",
                "description", "Average speed and delay at observed crossing passages",
                "byTrain", speedByTrain
        ));

        result.put("waitingTime", Map.of(
                "estimated", Map.of(
                        "dataKind", "ESTIMATED",
                        "description", "Estimated road closure duration per observed passage (model: threshold lead + train length + clearance)",
                        "byPhatak", closureEstimates
                ),
                "predictedState", Map.of(
                        "dataKind", "PREDICTED",
                        "description", "Average time the predicted state stayed CLOSED",
                        "byPhatak", predictedClosedDurations
                )
        ));

        result.put("closurePatterns", Map.of(
                "dataKind", "PREDICTED",
                "description", "Predicted CLOSED transitions by hour of day (IST)",
                "byHour", closuresByHour
        ));

        result.put("predictionAccuracy", Map.of(
                "dataKind", "RECORDED",
                "description", "Logged prediction vs observed passage (error = predicted − observed)",
                "byHorizon", errorByHorizon,
                "bySource", errorBySource,
                "recent", recentEvaluations
        ));

        result.put("sourceDistribution", Map.of(
                "dataKind", "PREDICTED",
                "description", "Prediction source used for logged predictions and for gate transitions",
                "predictions", sourceDistributionList,
                "gateTransitions", gateSourceDistributionList
        ));

        result.put("apiUsage", Map.of(
                "dataKind", "API_LOG",
                "description", "RailRadar API calls (all modes)",
                "byDay", apiByDay,
                "byStatus", apiByStatus
        ));

        return result;
    }
}
