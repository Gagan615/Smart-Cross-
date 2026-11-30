package com.smartcross.gate;

import com.smartcross.config.Constants;
import com.smartcross.config.CorridorConfig;
import com.smartcross.prediction.FallbackPredictor;
import com.smartcross.settings.Thresholds;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.*;

@Component
public class GroupedClosureDetector {

    private final CorridorConfig corridor;

    public GroupedClosureDetector(CorridorConfig corridor) {
        this.corridor = corridor;
    }

    public static class CrossingWindow {
        public int phatakNumber;
        public String predictedState;
        public Double etaSeconds;
        public Instant predictedArrival;
        public Instant predictedClosureStart;
        public Instant predictedReopen;
        public Long closureDurationSeconds;
        public String confidence;
        public String source;
    }

    public static class GroupedAdvisory {
        public String id;
        public String groupId;
        public String groupName;
        public String trainNumber;
        public String trainName;
        public String direction;
        public List<Integer> sequence = new ArrayList<>();
        public List<CrossingWindow> crossings = new ArrayList<>();
        public Instant windowStart;
        public Instant windowEnd;
        public boolean predictedWindowsOverlap;
        public long arrivalGapSeconds;
        public String confidence;
        public String source;
        public String mode;
        public String message;
    }

    private static final Set<String> ACTIVE_STATES = Set.of(
        Constants.GateStatus.CLOSING_SOON,
        Constants.GateStatus.CLOSED,
        Constants.GateStatus.OPENING_SOON
    );

    public List<GroupedAdvisory> detectGroupedClosures(Map<Integer, List<GateStateMachine.ImpactItem>> itemsByCrossing, Thresholds t) {
        List<GroupedAdvisory> advisories = new ArrayList<>();
        double horizon = t.CLOSING_SOON_THRESHOLD_MINUTES * 60.0;

        for (CorridorConfig.Group group : corridor.GROUPS) {
            Map<String, List<GateStateMachine.ImpactItem>> perTrain = new HashMap<>();

            for (int num : group.crossings) {
                List<GateStateMachine.ImpactItem> items = itemsByCrossing.get(num);
                if (items == null) continue;
                for (GateStateMachine.ImpactItem item : items) {
                    FallbackPredictor.SingleCrossingPrediction p = item.prediction;
                    if (p == null || "UNKNOWN".equals(p.status)) continue;

                    boolean relevant = ACTIVE_STATES.contains(item.impact.state) ||
                        ("APPROACHING".equals(p.status) && p.etaSeconds != null && p.etaSeconds <= horizon + 300.0);
                    if (!relevant || ("PASSED".equals(p.status) && p.cleared)) continue;

                    perTrain.computeIfAbsent(p.trainNumber, k -> new ArrayList<>()).add(item);
                }
            }

            for (Map.Entry<String, List<GateStateMachine.ImpactItem>> entry : perTrain.entrySet()) {
                String trainNumber = entry.getKey();
                List<GateStateMachine.ImpactItem> entries = entry.getValue();

                if (entries.size() < 2) continue;
                if (entries.stream().noneMatch(e -> ACTIVE_STATES.contains(e.impact.state))) continue;

                entries.sort(Comparator.comparing(a -> a.prediction.predictedArrival != null ? a.prediction.predictedArrival : Instant.MAX));

                List<CrossingWindow> windows = new ArrayList<>();
                for (GateStateMachine.ImpactItem e : entries) {
                    CrossingWindow w = new CrossingWindow();
                    w.phatakNumber = e.prediction.phatakNumber;
                    w.predictedState = e.impact.state;
                    w.etaSeconds = e.prediction.etaSeconds;
                    w.predictedArrival = e.prediction.predictedArrival;
                    w.predictedClosureStart = e.prediction.predictedClosureStart;
                    w.predictedReopen = e.prediction.predictedReopen;
                    w.closureDurationSeconds = e.prediction.closureDurationSeconds;
                    w.confidence = e.prediction.confidence;
                    w.source = e.prediction.source;
                    windows.add(w);
                }

                boolean overlap = true;
                for (int i = 1; i < windows.size(); i++) {
                    CrossingWindow prev = windows.get(i - 1);
                    CrossingWindow curr = windows.get(i);
                    if (curr.predictedClosureStart == null || prev.predictedReopen == null ||
                        curr.predictedClosureStart.isAfter(prev.predictedReopen)) {
                        overlap = false;
                        break;
                    }
                }

                CrossingWindow firstW = windows.get(0);
                CrossingWindow lastW = windows.get(windows.size() - 1);
                long gapSeconds = 0;
                if (firstW.predictedArrival != null && lastW.predictedArrival != null) {
                    gapSeconds = Math.round((lastW.predictedArrival.toEpochMilli() - firstW.predictedArrival.toEpochMilli()) / 1000.0);
                }

                FallbackPredictor.SingleCrossingPrediction p0 = entries.get(0).prediction;
                CorridorConfig.DirectionInfo dir = corridor.DIRECTIONS.get(p0.direction);

                StringBuilder seqBuilder = new StringBuilder();
                List<Integer> seqList = new ArrayList<>();
                for (int i = 0; i < windows.size(); i++) {
                    if (i > 0) seqBuilder.append(" → ");
                    seqBuilder.append(windows.get(i).phatakNumber);
                    seqList.add(windows.get(i).phatakNumber);
                }

                Instant winStart = windows.stream()
                    .map(w -> w.predictedClosureStart)
                    .filter(Objects::nonNull)
                    .min(Instant::compareTo).orElse(Instant.now());
                Instant winEnd = windows.stream()
                    .map(w -> w.predictedReopen)
                    .filter(Objects::nonNull)
                    .max(Instant::compareTo).orElse(Instant.now());

                String minConf = Constants.Confidence.HIGH;
                for (CrossingWindow w : windows) {
                    if (Constants.Confidence.RANK.getOrDefault(w.confidence, 0) < Constants.Confidence.RANK.getOrDefault(minConf, 0)) {
                        minConf = w.confidence;
                    }
                }

                GroupedAdvisory adv = new GroupedAdvisory();
                adv.id = group.id + ":" + trainNumber;
                adv.groupId = group.id;
                adv.groupName = group.name;
                adv.trainNumber = trainNumber;
                adv.trainName = p0.trainName;
                adv.direction = p0.direction;
                adv.sequence = seqList;
                adv.crossings = windows;
                adv.windowStart = winStart;
                adv.windowEnd = winEnd;
                adv.predictedWindowsOverlap = overlap;
                adv.arrivalGapSeconds = gapSeconds;
                adv.confidence = minConf;
                adv.source = p0.source;
                adv.mode = p0.mode;
                adv.message = "Train " + trainNumber + (dir != null ? " (" + dir.shortCode + ")" : "") +
                    " is predicted to affect Phataks " + seqBuilder + " in sequence " +
                    "(~" + Math.max(1, Math.round(gapSeconds / 60.0)) + " min apart). " +
                    (overlap ? "Predicted closure windows overlap; " : "Predicted closure windows do not overlap; ") +
                    "actual barrier timings may differ.";

                advisories.add(adv);
            }
        }
        return advisories;
    }
}
