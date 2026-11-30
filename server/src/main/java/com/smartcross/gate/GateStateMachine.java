package com.smartcross.gate;

import com.smartcross.config.Constants;
import com.smartcross.prediction.FallbackPredictor;
import com.smartcross.settings.Thresholds;

import java.time.Instant;
import java.util.*;

public class GateStateMachine {

    public static class ImpactResult {
        public String state;
        public String reason;

        public ImpactResult(String state, String reason) {
            this.state = state;
            this.reason = reason;
        }
    }

    public static class ImpactItem {
        public FallbackPredictor.SingleCrossingPrediction prediction;
        public ImpactResult impact;

        public ImpactItem(FallbackPredictor.SingleCrossingPrediction prediction, ImpactResult impact) {
            this.prediction = prediction;
            this.impact = impact;
        }
    }

    public static class CrossingAggregate {
        public String state;
        public String reason;
        public FallbackPredictor.SingleCrossingPrediction controlling;
        public List<ImpactItem> contributors;

        public CrossingAggregate(String state, String reason, FallbackPredictor.SingleCrossingPrediction controlling, List<ImpactItem> contributors) {
            this.state = state;
            this.reason = reason;
            this.controlling = controlling;
            this.contributors = contributors;
        }
    }

    public static class Transition {
        public int phatakNumber;
        public String previousStatus;
        public String newStatus;
        public String reason;
        public String trainNumber;
        public String source;
        public String confidence;
        public Long previousStateDurationSeconds;
        public Instant timestamp;
    }

    public static class GateStatusInfo {
        public String state;
        public Instant since;
        public String pendingState;

        public GateStatusInfo(String state, Instant since, String pendingState) {
            this.state = state;
            this.since = since;
            this.pendingState = pendingState;
        }
    }

    private static class CrossingMemory {
        String state = Constants.GateStatus.UNKNOWN;
        Instant since;
        PendingState pending;

        CrossingMemory(Instant now) {
            this.since = now;
        }
    }

    private static class PendingState {
        String state;
        Instant since;

        PendingState(String state, Instant since) {
            this.state = state;
            this.since = since;
        }
    }

    private final Map<Integer, CrossingMemory> crossings = new HashMap<>();

    public static ImpactResult trainImpact(FallbackPredictor.SingleCrossingPrediction p, Thresholds t) {
        String S_OPEN = Constants.GateStatus.OPEN;
        String S_CLOSING_SOON = Constants.GateStatus.CLOSING_SOON;
        String S_CLOSED = Constants.GateStatus.CLOSED;
        String S_OPENING_SOON = Constants.GateStatus.OPENING_SOON;
        String S_UNKNOWN = Constants.GateStatus.UNKNOWN;

        if (p == null || "UNKNOWN".equals(p.status)) {
            return new ImpactResult(S_UNKNOWN, p != null && p.reason != null ? p.reason : "No prediction");
        }

        Double eta = p.etaSeconds;
        double closingSoonS = t.CLOSING_SOON_THRESHOLD_MINUTES * 60.0;
        double closedEtaS = t.CLOSED_ETA_MINUTES * 60.0;
        String tn = "Train " + p.trainNumber;

        if (p.positional) {
            if ("AT_CROSSING".equals(p.status)) {
                return new ImpactResult(S_CLOSED, tn + " predicted to be at the crossing");
            }
            if ("PASSED".equals(p.status)) {
                return p.cleared
                    ? new ImpactResult(S_OPEN, tn + " has cleared the crossing")
                    : new ImpactResult(S_OPENING_SOON, tn + " has passed; clearance pending");
            }
            if (!p.stoppedNow && p.distanceMeters != null && p.distanceMeters <= t.CLOSED_DISTANCE_METERS) {
                return new ImpactResult(S_CLOSED, tn + " within " + p.distanceMeters.intValue() + " m (closure threshold " + (int)t.CLOSED_DISTANCE_METERS + " m)");
            }
            if (eta != null && eta <= closedEtaS) {
                return new ImpactResult(S_CLOSED, tn + " ETA " + Math.round(eta) + " s (closure threshold " + t.CLOSED_ETA_MINUTES + " min)");
            }
            if (eta != null && eta <= closingSoonS) {
                return new ImpactResult(S_CLOSING_SOON, tn + " ETA " + Math.round(eta / 60.0) + " min");
            }
            return new ImpactResult(S_OPEN, tn + " ETA " + (eta != null ? Math.round(eta / 60.0) : 0) + " min");
        }

        if ("PASSED".equals(p.status)) {
            return new ImpactResult(S_OPEN, tn + " expected to have passed (" + p.source + ")");
        }
        if ("DUE".equals(p.status)) {
            return new ImpactResult(S_CLOSING_SOON, tn + " due now per " + p.source + " (unconfirmed, no live position)");
        }
        if (eta != null && eta <= closingSoonS) {
            return new ImpactResult(S_CLOSING_SOON, tn + " expected in ~" + Math.max(1, Math.round(eta / 60.0)) + " min (" + p.source + ", no live position)");
        }
        return new ImpactResult(S_OPEN, tn + " expected in ~" + (eta != null ? Math.round(eta / 60.0) : 0) + " min (" + p.source + ")");
    }

    public static CrossingAggregate aggregateCrossing(List<ImpactItem> items, Thresholds t) {
        String S_OPEN = Constants.GateStatus.OPEN;
        String S_CLOSING_SOON = Constants.GateStatus.CLOSING_SOON;
        String S_CLOSED = Constants.GateStatus.CLOSED;
        String S_OPENING_SOON = Constants.GateStatus.OPENING_SOON;
        String S_UNKNOWN = Constants.GateStatus.UNKNOWN;

        if (items == null || items.isEmpty()) {
            return new CrossingAggregate(S_OPEN, "No train predicted", null, Collections.emptyList());
        }

        List<ImpactItem> closed = items.stream().filter(i -> S_CLOSED.equals(i.impact.state)).toList();
        if (!closed.isEmpty()) {
            ImpactItem c = earliest(closed);
            String others = closed.size() > 1 ? " (+" + (closed.size() - 1) + " more train" + (closed.size() > 2 ? "s" : "") + ")" : "";
            return new CrossingAggregate(S_CLOSED, c.impact.reason + others, c.prediction, items);
        }

        List<ImpactItem> opening = items.stream().filter(i -> S_OPENING_SOON.equals(i.impact.state)).toList();
        List<ImpactItem> closing = items.stream().filter(i -> S_CLOSING_SOON.equals(i.impact.state)).toList();

        if (!opening.isEmpty()) {
            ImpactItem clearing = opening.stream()
                .max(Comparator.comparing(a -> a.prediction.predictedReopen != null ? a.prediction.predictedReopen : Instant.MIN))
                .orElse(opening.get(0));
            Instant reopenAt = clearing.prediction.predictedReopen;

            ImpactItem follower = null;
            if (reopenAt != null) {
                follower = items.stream()
                    .filter(i -> i.prediction.positional && "APPROACHING".equals(i.prediction.status) && i.prediction.predictedClosureStart != null)
                    .filter(i -> i.prediction.predictedClosureStart.toEpochMilli() <= reopenAt.toEpochMilli() + (long)(t.BACK_TO_BACK_GAP_SECONDS * 1000.0))
                    .findFirst().orElse(null);
            }

            if (follower != null) {
                return new CrossingAggregate(
                    S_CLOSED,
                    "Train " + clearing.prediction.trainNumber + " clearing but Train " + follower.prediction.trainNumber + " follows closely; crossing expected to stay closed",
                    follower.prediction,
                    items
                );
            }
            String next = !closing.isEmpty() ? "; next: " + earliest(closing).impact.reason : "";
            return new CrossingAggregate(S_OPENING_SOON, clearing.impact.reason + next, clearing.prediction, items);
        }

        if (!closing.isEmpty()) {
            ImpactItem c = earliest(closing);
            return new CrossingAggregate(S_CLOSING_SOON, c.impact.reason, c.prediction, items);
        }

        List<ImpactItem> unknown = items.stream().filter(i -> S_UNKNOWN.equals(i.impact.state)).toList();
        if (!unknown.isEmpty()) {
            return new CrossingAggregate(S_UNKNOWN, unknown.get(0).impact.reason, unknown.get(0).prediction, items);
        }

        ImpactItem upcoming = items.stream()
            .filter(i -> "APPROACHING".equals(i.prediction.status))
            .min(Comparator.comparingDouble(i -> i.prediction.etaSeconds != null ? i.prediction.etaSeconds : Double.POSITIVE_INFINITY))
            .orElse(null);

        return new CrossingAggregate(
            S_OPEN,
            upcoming != null ? "No train within " + (int)t.CLOSING_SOON_THRESHOLD_MINUTES + " min (next: " + upcoming.impact.reason + ")" : "No train predicted within the look-ahead window",
            upcoming != null ? upcoming.prediction : null,
            items
        );
    }

    private static ImpactItem earliest(List<ImpactItem> list) {
        return list.stream().min((a, b) -> {
            int pa = a.prediction.positional ? 0 : 1;
            int pb = b.prediction.positional ? 0 : 1;
            if (pa != pb) return Integer.compare(pa, pb);
            double etaA = a.prediction.etaSeconds != null ? a.prediction.etaSeconds : Double.POSITIVE_INFINITY;
            double etaB = b.prediction.etaSeconds != null ? b.prediction.etaSeconds : Double.POSITIVE_INFINITY;
            return Double.compare(etaA, etaB);
        }).orElse(list.get(0));
    }

    public static boolean isImmediate(String from, String to) {
        if (Objects.equals(from, to)) return true;
        if (Constants.GateStatus.UNKNOWN.equals(from)) return true;
        int sevFrom = Constants.GateStatus.SEVERITY.getOrDefault(from, -1);
        int sevTo = Constants.GateStatus.SEVERITY.getOrDefault(to, -1);
        if (sevTo > sevFrom) return true;
        if (Constants.GateStatus.CLOSED.equals(from) && Constants.GateStatus.OPENING_SOON.equals(to)) return true;
        if (Constants.GateStatus.OPENING_SOON.equals(from) && Constants.GateStatus.OPEN.equals(to)) return true;
        return false;
    }

    public synchronized void reset() {
        crossings.clear();
    }

    public synchronized GateStatusInfo get(int number) {
        CrossingMemory m = crossings.get(number);
        if (m == null) return new GateStatusInfo(Constants.GateStatus.UNKNOWN, null, null);
        return new GateStatusInfo(m.state, m.since, m.pending != null ? m.pending.state : null);
    }

    public synchronized Transition apply(int number, CrossingAggregate aggregate, Instant now, Thresholds t) {
        CrossingMemory cur = crossings.computeIfAbsent(number, k -> new CrossingMemory(now));
        String target = aggregate.state;

        if (Objects.equals(target, cur.state)) {
            cur.pending = null;
            return null;
        }

        if (!isImmediate(cur.state, target)) {
            if (cur.pending == null || !Objects.equals(cur.pending.state, target)) {
                cur.pending = new PendingState(target, now);
                return null;
            }
            if ((now.toEpochMilli() - cur.pending.since.toEpochMilli()) / 1000.0 < t.DOWNGRADE_CONFIRM_SECONDS) {
                return null;
            }
        }

        Transition tr = new Transition();
        tr.phatakNumber = number;
        tr.previousStatus = cur.state;
        tr.newStatus = target;
        tr.reason = aggregate.reason;
        tr.trainNumber = aggregate.controlling != null ? aggregate.controlling.trainNumber : null;
        tr.source = aggregate.controlling != null ? aggregate.controlling.source : null;
        tr.confidence = aggregate.controlling != null ? aggregate.controlling.confidence : null;
        tr.previousStateDurationSeconds = cur.since != null ? Math.round((now.toEpochMilli() - cur.since.toEpochMilli()) / 1000.0) : null;
        tr.timestamp = now;

        cur.state = target;
        cur.since = now;
        cur.pending = null;
        return tr;
    }
}
