package com.smartcross.prediction;

import com.smartcross.settings.Thresholds;

import java.time.Instant;
import java.util.List;

public final class EtaCalculator {
    private EtaCalculator() {}

    public static final double STOPPED_SPEED_KMH = 3.0;

    public static double kmhToMps(double v) {
        return (v * 1000.0) / 3600.0;
    }

    public static double clamp(double v, double lo, double hi) {
        return Math.min(hi, Math.max(lo, v));
    }

    public static class EffectiveSpeedResult {
        public double speedKmh;
        public String basis;
        public boolean stopped;

        public EffectiveSpeedResult(double speedKmh, String basis, boolean stopped) {
            this.speedKmh = speedKmh;
            this.basis = basis;
            this.stopped = stopped;
        }
    }

    public static class ClosureWindowResult {
        public Instant closureStart;
        public Instant reopen;
        public long durationSeconds;

        public ClosureWindowResult(Instant closureStart, Instant reopen, long durationSeconds) {
            this.closureStart = closureStart;
            this.reopen = reopen;
            this.durationSeconds = durationSeconds;
        }
    }

    public static class CrossingPredictionResult {
        public String status;
        public boolean cleared;
        public Double distanceMeters;
        public Double etaSeconds;
        public Instant predictedArrival;
        public Instant predictedClosureStart;
        public Instant predictedReopen;
        public Long closureDurationSeconds;

        public CrossingPredictionResult() {}
    }

    public static EffectiveSpeedResult effectiveSpeed(Double measuredKmh, List<Double> recentKmh, Double historicalKmh, Thresholds t) {
        double min = t.MIN_EFFECTIVE_SPEED_KMH;
        double max = t.MAX_TRAIN_SPEED_KMH;

        Double recentAvg = null;
        if (recentKmh != null && !recentKmh.isEmpty()) {
            double sum = 0;
            int count = 0;
            for (Double v : recentKmh) {
                if (v != null && v > STOPPED_SPEED_KMH) {
                    sum += v;
                    count++;
                }
            }
            if (count > 0) recentAvg = sum / count;
        }

        double fallback = (historicalKmh != null && historicalKmh > STOPPED_SPEED_KMH)
            ? historicalKmh : t.DEFAULT_CORRIDOR_SPEED_KMH;

        if (measuredKmh != null && measuredKmh > STOPPED_SPEED_KMH) {
            double v = recentAvg != null ? 0.7 * measuredKmh + 0.3 * recentAvg : measuredKmh;
            return new EffectiveSpeedResult(clamp(v, min, max), recentAvg != null ? "MEASURED_BLENDED" : "MEASURED", false);
        }
        if (measuredKmh != null && measuredKmh <= STOPPED_SPEED_KMH) {
            double v = recentAvg != null ? recentAvg : fallback;
            return new EffectiveSpeedResult(clamp(v, min, max), "STOPPED_ASSUMED_RESTART", true);
        }
        if (recentAvg != null) {
            return new EffectiveSpeedResult(clamp(recentAvg, min, max), "RECENT_AVERAGE", false);
        }
        return new EffectiveSpeedResult(
            clamp(fallback, min, max),
            historicalKmh != null ? "HISTORICAL_AVERAGE" : "DEFAULT_CORRIDOR_SPEED",
            false
        );
    }

    public static ClosureWindowResult closureWindow(Instant arrival, double speedKmh, Thresholds t, boolean stopped) {
        double v = kmhToMps(Math.max(speedKmh, t.MIN_EFFECTIVE_SPEED_KMH));
        double leadByDistance = stopped ? 0.0 : t.CLOSED_DISTANCE_METERS / v;
        double lead = Math.max(leadByDistance, t.CLOSED_ETA_MINUTES * 60.0);
        double clear = (t.TRAIN_LENGTH_METERS + t.CLEARANCE_DISTANCE_METERS) / v + t.CLEARANCE_BUFFER_SECONDS;

        Instant closureStart = arrival.minusMillis((long) (lead * 1000.0));
        Instant reopen = arrival.plusMillis((long) (clear * 1000.0));
        long durationSeconds = Math.round((reopen.toEpochMilli() - closureStart.toEpochMilli()) / 1000.0);
        return new ClosureWindowResult(closureStart, reopen, durationSeconds);
    }

    public static CrossingPredictionResult positionalCrossingPrediction(double distanceAheadMeters, EffectiveSpeedResult speed, double dwellSeconds, Instant now, Thresholds t) {
        double v = kmhToMps(speed.speedKmh);
        if (!(v > 0)) return null;

        CrossingPredictionResult r = new CrossingPredictionResult();
        if (distanceAheadMeters > 0) {
            double etaSeconds = Math.round(dwellSeconds + distanceAheadMeters / v);
            Instant arrival = now.plusMillis((long) (etaSeconds * 1000.0));
            ClosureWindowResult w = closureWindow(arrival, speed.speedKmh, t, speed.stopped);

            r.status = "APPROACHING";
            r.distanceMeters = (double) Math.round(distanceAheadMeters);
            r.etaSeconds = etaSeconds;
            r.predictedArrival = arrival;
            r.predictedClosureStart = w.closureStart;
            r.predictedReopen = w.reopen;
            r.closureDurationSeconds = w.durationSeconds;
            return r;
        }

        double passedSeconds = Math.round(-distanceAheadMeters / v);
        Instant arrival = now.minusMillis((long) (passedSeconds * 1000.0));
        ClosureWindowResult w = closureWindow(arrival, speed.speedKmh, t, false);
        boolean tailPassed = -distanceAheadMeters >= t.TRAIN_LENGTH_METERS;
        boolean cleared = -distanceAheadMeters >= t.TRAIN_LENGTH_METERS + t.CLEARANCE_DISTANCE_METERS && !now.isBefore(w.reopen);

        r.status = tailPassed ? "PASSED" : "AT_CROSSING";
        r.cleared = cleared;
        r.distanceMeters = (double) Math.round(distanceAheadMeters);
        r.etaSeconds = 0.0;
        r.predictedArrival = arrival;
        r.predictedClosureStart = w.closureStart;
        r.predictedReopen = cleared ? w.reopen : Instant.ofEpochMilli(Math.max(w.reopen.toEpochMilli(), now.toEpochMilli() + 1000L));
        r.closureDurationSeconds = w.durationSeconds;
        return r;
    }

    public static CrossingPredictionResult timeBasedCrossingPrediction(Instant arrival, Instant now, Thresholds t) {
        CrossingPredictionResult r = new CrossingPredictionResult();
        double etaSeconds = Math.round((arrival.toEpochMilli() - now.toEpochMilli()) / 1000.0);
        ClosureWindowResult w = closureWindow(arrival, t.DEFAULT_CORRIDOR_SPEED_KMH, t, false);
        double uncertainty = t.SCHEDULE_UNCERTAINTY_MINUTES * 60.0;

        String status = "APPROACHING";
        if (etaSeconds <= 0) {
            status = -etaSeconds > uncertainty ? "PASSED" : "DUE";
        }

        r.status = status;
        r.cleared = "PASSED".equals(status) && !now.isBefore(w.reopen);
        r.distanceMeters = null;
        r.etaSeconds = Math.max(0.0, etaSeconds);
        r.predictedArrival = arrival;
        r.predictedClosureStart = w.closureStart;
        r.predictedReopen = w.reopen;
        r.closureDurationSeconds = w.durationSeconds;
        return r;
    }
}
