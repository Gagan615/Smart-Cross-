package com.smartcross.prediction;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class PredictionSmoother {

    public static class SmoothResult {
        public double etaSeconds;
        public double adjustedBy;
        public boolean outlier;

        public SmoothResult(double etaSeconds, double adjustedBy, boolean outlier) {
            this.etaSeconds = etaSeconds;
            this.adjustedBy = adjustedBy;
            this.outlier = outlier;
        }
    }

    private static class State {
        double eta;
        long at;
        String source;
        int pendingJumps;

        State(double eta, long at, String source, int pendingJumps) {
            this.eta = eta;
            this.at = at;
            this.source = source;
            this.pendingJumps = pendingJumps;
        }
    }

    private final double alpha;
    private final double outlierSeconds;
    private final double maxGapSeconds;
    private final Map<String, State> state = new ConcurrentHashMap<>();

    public PredictionSmoother() {
        this(0.4, 120.0, 180.0);
    }

    public PredictionSmoother(double alpha, double outlierSeconds, double maxGapSeconds) {
        this.alpha = alpha;
        this.outlierSeconds = outlierSeconds;
        this.maxGapSeconds = maxGapSeconds;
    }

    private String key(String mode, String trainNumber, int phatakNumber) {
        return mode + ":" + trainNumber + ":" + phatakNumber;
    }

    public synchronized SmoothResult smooth(String mode, String trainNumber, int phatakNumber, Double rawEtaSeconds, String source, Instant now) {
        String k = key(mode, trainNumber, phatakNumber);
        if (rawEtaSeconds == null || !Double.isFinite(rawEtaSeconds)) {
            state.remove(k);
            return new SmoothResult(rawEtaSeconds != null ? rawEtaSeconds : 0.0, 0.0, false);
        }
        if (rawEtaSeconds <= 0.0) {
            state.remove(k);
            return new SmoothResult(0.0, 0.0, false);
        }

        State prev = state.get(k);
        long nowMs = now.toEpochMilli();
        if (prev == null || !prev.source.equals(source) || (nowMs - prev.at) / 1000.0 > maxGapSeconds) {
            state.put(k, new State(rawEtaSeconds, nowMs, source, 0));
            return new SmoothResult(rawEtaSeconds, 0.0, false);
        }

        double expected = Math.max(0.0, prev.eta - (nowMs - prev.at) / 1000.0);
        double delta = rawEtaSeconds - expected;
        double next;
        boolean outlier = false;
        int pendingJumps = 0;

        if (Math.abs(delta) > outlierSeconds) {
            pendingJumps = prev.pendingJumps + 1;
            if (pendingJumps >= 2) {
                next = rawEtaSeconds;
                pendingJumps = 0;
            } else {
                outlier = true;
                next = expected + Math.signum(delta) * outlierSeconds * alpha;
            }
        } else {
            next = expected + alpha * delta;
        }

        if (rawEtaSeconds < 60.0) {
            next = Math.min(next, rawEtaSeconds);
        }
        next = Math.max(0.0, Math.round(next));
        state.put(k, new State(next, nowMs, source, pendingJumps));
        return new SmoothResult(next, next - rawEtaSeconds, outlier);
    }

    public void forgetTrain(String mode, String trainNumber) {
        String prefix = mode + ":" + trainNumber + ":";
        state.keySet().removeIf(k -> k.startsWith(prefix));
    }

    public void clearMode(String mode) {
        String prefix = mode + ":";
        state.keySet().removeIf(k -> k.startsWith(prefix));
    }
}
