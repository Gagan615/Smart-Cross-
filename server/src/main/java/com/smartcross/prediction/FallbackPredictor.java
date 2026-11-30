package com.smartcross.prediction;

import com.smartcross.config.Constants;
import com.smartcross.config.CorridorConfig;
import com.smartcross.settings.Thresholds;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.*;

@Component
public class FallbackPredictor {

    private final CorridorConfig corridor;

    public FallbackPredictor(CorridorConfig corridor) {
        this.corridor = corridor;
    }

    public static final double RESTART_ASSUME_SECONDS = 120.0;
    public static final double DEFAULT_STATION_DWELL_S = 120.0;
    public static final double SIGNAL_STOP_RESTART_S = 60.0;
    public static final double MAX_REASONABLE_ETA_S = 6.0 * 3600.0;

    public static class Observation {
        public Double chainage;
        public Double speedKmh;
        public Instant observedAt;
        public Double delayMinutes;
        public boolean atStation;
        public String currentStationCode;
        public String positionMethod;
        public String dataSource; // 'LIVE_API' or 'SIMULATION'

        public Observation() {}

        public Observation(Double chainage, Double speedKmh, Instant observedAt, Double delayMinutes, boolean atStation, String currentStationCode, String positionMethod, String dataSource) {
            this.chainage = chainage;
            this.speedKmh = speedKmh;
            this.observedAt = observedAt;
            this.delayMinutes = delayMinutes;
            this.atStation = atStation;
            this.currentStationCode = currentStationCode;
            this.positionMethod = positionMethod;
            this.dataSource = dataSource;
        }
    }

    public static class CorridorTiming {
        public String direction;
        public String journeyStartDate;
        public String entryCode;
        public String exitCode;
        public Instant entryTime;
        public Instant exitTime;
        public Double ptaKm;
        public Double dbnKm;
        public Instant ptaArrival;
        public Instant ptaDeparture;
        public Instant dbnArrival;
        public Instant dbnDeparture;
        public boolean runsOnDate;
        public boolean synthetic;
    }

    public static class KnownDelay {
        public double minutes;
        public Instant observedAt;

        public KnownDelay(double minutes, Instant observedAt) {
            this.minutes = minutes;
            this.observedAt = observedAt;
        }
    }

    public static class HistoricalStat {
        public double meanOffsetSeconds;
        public int samples;
        public double stdSeconds;

        public HistoricalStat(double meanOffsetSeconds, int samples, double stdSeconds) {
            this.meanOffsetSeconds = meanOffsetSeconds;
            this.samples = samples;
            this.stdSeconds = stdSeconds;
        }
    }

    public static class TrainState {
        public String trainNumber;
        public String trainName = "";
        public String mode = Constants.Mode.SIMULATION;
        public String direction = Constants.Direction.UNKNOWN;
        public Observation lastObservation;
        public List<Double> recentSpeeds = new ArrayList<>();
        public Double historicalSpeedKmh;
        public CorridorTiming timing;
        public KnownDelay knownDelay;
        public Map<Integer, HistoricalStat> historical = new HashMap<>();
        public int outlierStreak = 0;
        public int reverseStreak = 0;
        public Map<Integer, String> lastStatuses = new HashMap<>();
        public Instant finishedAt;
        public boolean isSimulated;
        public Map<String, Object> meta = new HashMap<>();
    }

    public static class SingleCrossingPrediction {
        public String trainNumber;
        public String trainName;
        public String direction;
        public String mode;
        public int phatakNumber;
        public String status = "UNKNOWN";
        public String impact = Constants.GateStatus.OPEN;
        public String source = Constants.PredictionSource.UNKNOWN;
        public int level = 6;
        public String confidence = Constants.Confidence.NONE;
        public Double distanceMeters;
        public Double etaSeconds;
        public Double rawEtaSeconds;
        public Instant predictedArrival;
        public Instant predictedClosureStart;
        public Instant predictedReopen;
        public Long closureDurationSeconds;
        public Double effectiveSpeedKmh;
        public String speedBasis;
        public Double dataAgeSeconds;
        public String dataSource;
        public boolean isSimulated;
        public boolean stoppedNow;
        public boolean positional;
        public boolean cleared;
        public Instant calculatedAt;
        public String reason;
    }

    public static class TrainPredictionResult {
        public String trainNumber;
        public String trainName;
        public String direction;
        public String mode;
        public String source;
        public int level;
        public String confidence;
        public Double positionChainage;
        public Double dataAgeSeconds;
        public Double effectiveSpeedKmh;
        public boolean stopped;
        public List<SingleCrossingPrediction> predictions = new ArrayList<>();
        public String reason;
        public Instant calculatedAt;
    }

    public static class EstimatedPosition {
        public double chainage;
        public double ageSeconds;
        public EtaCalculator.EffectiveSpeedResult speed;
        public double travelledMeters;

        public EstimatedPosition(double chainage, double ageSeconds, EtaCalculator.EffectiveSpeedResult speed, double travelledMeters) {
            this.chainage = chainage;
            this.ageSeconds = ageSeconds;
            this.speed = speed;
            this.travelledMeters = travelledMeters;
        }
    }

    public double stationDwellSeconds(TrainState train, Instant now) {
        Observation obs = train.lastObservation;
        CorridorTiming timing = train.timing;
        if (obs == null || !obs.atStation || timing == null) return DEFAULT_STATION_DWELL_S;
        Instant dep = "PTA".equals(obs.currentStationCode) ? timing.ptaDeparture : "DBN".equals(obs.currentStationCode) ? timing.dbnDeparture : null;
        if (dep == null) return DEFAULT_STATION_DWELL_S;
        double delay = obs.delayMinutes != null ? obs.delayMinutes : 0.0;
        double s = (dep.toEpochMilli() + (long)(delay * 60000.0) - now.toEpochMilli()) / 1000.0;
        return Math.min(15.0 * 60.0, Math.max(30.0, Math.round(s)));
    }

    public EstimatedPosition estimatePosition(TrainState train, Instant now, Thresholds t) {
        Observation obs = train.lastObservation;
        double ageSeconds = Math.max(0.0, (now.toEpochMilli() - obs.observedAt.toEpochMilli()) / 1000.0);
        CorridorConfig.DirectionInfo dirInfo = corridor.DIRECTIONS.get(train.direction);
        int sign = dirInfo != null ? dirInfo.sign : 1;

        EtaCalculator.EffectiveSpeedResult speed = EtaCalculator.effectiveSpeed(obs.speedKmh, train.recentSpeeds, train.historicalSpeedKmh, t);
        double travelled;
        if (speed.stopped || obs.atStation) {
            double hold = obs.atStation ? stationDwellSeconds(train, obs.observedAt) : RESTART_ASSUME_SECONDS;
            travelled = Math.max(0.0, ageSeconds - hold) * EtaCalculator.kmhToMps(speed.speedKmh);
        } else {
            travelled = ageSeconds * EtaCalculator.kmhToMps(speed.speedKmh);
        }

        CorridorConfig.CorridorEnds ends = corridor.corridorEnds(train.direction);
        double chainage = obs.chainage + sign * travelled;
        double limit = ends.exit + sign * 3000.0;
        if (sign > 0) chainage = Math.min(chainage, limit);
        else chainage = Math.max(chainage, limit);

        return new EstimatedPosition(chainage, ageSeconds, speed, travelled);
    }

    public static String minConfidence(String a, String b) {
        int rA = Constants.Confidence.RANK.getOrDefault(a, 0);
        int rB = Constants.Confidence.RANK.getOrDefault(b, 0);
        return rA <= rB ? a : b;
    }

    public static String positionalConfidence(int level, double ageSeconds, EtaCalculator.EffectiveSpeedResult speed, String positionMethod, Double etaSeconds) {
        String c;
        if (level == 1) {
            c = (ageSeconds <= 60.0 && !speed.stopped && speed.basis.startsWith("MEASURED") && !"STATION".equals(positionMethod))
                ? Constants.Confidence.HIGH : Constants.Confidence.MEDIUM;
        } else {
            c = ageSeconds <= 300.0 ? Constants.Confidence.MEDIUM : Constants.Confidence.LOW;
        }
        if (etaSeconds != null && etaSeconds > 30.0 * 60.0) c = minConfidence(c, Constants.Confidence.MEDIUM);
        if (etaSeconds != null && etaSeconds > 60.0 * 60.0) c = minConfidence(c, Constants.Confidence.LOW);
        return c;
    }

    public Instant scheduledCrossingTime(CorridorTiming timing, CorridorConfig.Crossing crossing) {
        CorridorConfig.CorridorEnds ends = corridor.corridorEnds(timing.direction);
        double frac = Math.abs(crossing.chainage - ends.entry) / corridor.CORRIDOR_LENGTH_M;
        long delta = Math.round(frac * (timing.exitTime.toEpochMilli() - timing.entryTime.toEpochMilli()));
        return timing.entryTime.plusMillis(delta);
    }

    public TrainPredictionResult predictTrain(TrainState train, Instant now, Thresholds t) {
        List<CorridorConfig.Crossing> crossings = corridor.crossingOrder(train.direction);
        if (!corridor.DIRECTIONS.containsKey(train.direction)) {
            return unknown(train, now, "Direction of travel unknown");
        }

        Observation obs = train.lastObservation;
        double ageSeconds = obs != null ? (now.toEpochMilli() - obs.observedAt.toEpochMilli()) / 1000.0 : Double.POSITIVE_INFINITY;

        // Levels 1 & 2: Positional
        if (obs != null && obs.chainage != null && Double.isFinite(obs.chainage) && ageSeconds <= t.MAX_DEAD_RECKONING_SECONDS && ageSeconds >= -60.0) {
            int level = ageSeconds <= t.STALE_DATA_THRESHOLD_SECONDS ? 1 : 2;
            String source = level == 1 ? Constants.PredictionSource.LIVE_POSITION : Constants.PredictionSource.LATEST_OBSERVATION;
            EstimatedPosition est = estimatePosition(train, now, t);
            boolean currentlyStopped = (obs.speedKmh != null && obs.speedKmh <= EtaCalculator.STOPPED_SPEED_KMH && est.travelledMeters == 0.0);
            double dwell = 0.0;
            if (currentlyStopped) {
                dwell = obs.atStation
                    ? Math.max(0.0, stationDwellSeconds(train, obs.observedAt) - ageSeconds)
                    : Math.max(0.0, SIGNAL_STOP_RESTART_S);
            }
            EtaCalculator.EffectiveSpeedResult speed = new EtaCalculator.EffectiveSpeedResult(est.speed.speedKmh, est.speed.basis, currentlyStopped);

            List<SingleCrossingPrediction> predictions = new ArrayList<>();
            for (CorridorConfig.Crossing c : crossings) {
                double d = corridor.distanceAhead(est.chainage, c.chainage, train.direction);
                EtaCalculator.CrossingPredictionResult p = EtaCalculator.positionalCrossingPrediction(d, speed, dwell, now, t);
                if (p == null || (p.etaSeconds != null && p.etaSeconds > MAX_REASONABLE_ETA_S)) {
                    predictions.add(unknownCrossing(train, c, now, "ETA out of plausible range"));
                    continue;
                }
                String conf = positionalConfidence(level, est.ageSeconds, speed, obs.positionMethod, p.etaSeconds);

                SingleCrossingPrediction scp = new SingleCrossingPrediction();
                scp.trainNumber = train.trainNumber;
                scp.trainName = train.trainName;
                scp.direction = train.direction;
                scp.mode = train.mode;
                scp.phatakNumber = c.number;
                scp.status = p.status;
                scp.cleared = p.cleared;
                scp.distanceMeters = p.distanceMeters;
                scp.etaSeconds = p.etaSeconds;
                scp.predictedArrival = p.predictedArrival;
                scp.predictedClosureStart = p.predictedClosureStart;
                scp.predictedReopen = p.predictedReopen;
                scp.closureDurationSeconds = p.closureDurationSeconds;
                scp.source = source;
                scp.level = level;
                scp.confidence = conf;
                scp.effectiveSpeedKmh = (double) Math.round(speed.speedKmh);
                scp.speedBasis = speed.basis;
                scp.dataAgeSeconds = (double) Math.round(est.ageSeconds);
                scp.dataSource = obs.dataSource;
                scp.isSimulated = train.isSimulated;
                scp.stoppedNow = currentlyStopped;
                scp.positional = true;
                scp.calculatedAt = now;
                predictions.add(scp);
            }

            TrainPredictionResult r = new TrainPredictionResult();
            r.trainNumber = train.trainNumber;
            r.trainName = train.trainName;
            r.direction = train.direction;
            r.mode = train.mode;
            r.source = source;
            r.level = level;

            String topConf = level == 1 ? Constants.Confidence.HIGH : Constants.Confidence.MEDIUM;
            for (SingleCrossingPrediction p : predictions) {
                if ("APPROACHING".equals(p.status)) { topConf = p.confidence; break; }
            }
            r.confidence = topConf;
            r.positionChainage = (double) Math.round(est.chainage);
            r.dataAgeSeconds = (double) Math.round(est.ageSeconds);
            r.effectiveSpeedKmh = (double) Math.round(speed.speedKmh);
            r.stopped = currentlyStopped;
            r.predictions = predictions;
            r.reason = level == 1
                ? "Live position (" + (obs.positionMethod != null ? obs.positionMethod : "observed") + ", " + Math.round(est.ageSeconds) + " s old)"
                : "Dead reckoning from observation " + Math.round(est.ageSeconds) + " s old";
            r.calculatedAt = now;
            return r;
        }

        // Levels 3-5: Time based
        CorridorTiming timing = train.timing;
        if (timing == null) {
            return unknown(train, now, obs != null ? "Position data too old and no timetable available" : "No position data and no timetable available");
        }

        boolean delayFresh = train.knownDelay != null &&
            (now.toEpochMilli() - train.knownDelay.observedAt.toEpochMilli()) / 60000.0 <= t.RECENT_DELAY_VALIDITY_MINUTES;

        int level;
        String source;
        String confidence;
        String reason;

        if (delayFresh) {
            level = 3;
            source = Constants.PredictionSource.TIMETABLE_WITH_DELAY;
            double delayAgeMin = (now.toEpochMilli() - train.knownDelay.observedAt.toEpochMilli()) / 60000.0;
            confidence = delayAgeMin <= 30.0 ? Constants.Confidence.MEDIUM : Constants.Confidence.LOW;
            reason = "Timetable + known delay of " + train.knownDelay.minutes + " min (observed " + Math.round(delayAgeMin) + " min ago)";
        } else {
            Map<Integer, HistoricalStat> hist = train.historical;
            boolean allHaveSamples = crossings.stream().allMatch(c -> hist.containsKey(c.number) && hist.get(c.number).samples >= t.MIN_HISTORICAL_SAMPLES);
            if (allHaveSamples) {
                level = 4;
                source = Constants.PredictionSource.HISTORICAL_AVERAGE;
                boolean tight = crossings.stream().allMatch(c -> hist.get(c.number).samples >= 2 * t.MIN_HISTORICAL_SAMPLES && hist.get(c.number).stdSeconds <= 180.0);
                confidence = tight ? Constants.Confidence.MEDIUM : Constants.Confidence.LOW;
                int minSamples = crossings.stream().mapToInt(c -> hist.get(c.number).samples).min().orElse(0);
                reason = "Historical average of " + minSamples + "+ observed passages";
            } else {
                level = 5;
                source = Constants.PredictionSource.TIMETABLE_ESTIMATE;
                confidence = Constants.Confidence.LOW;
                reason = "Scheduled timetable only (no live data or known delay)";
            }
        }

        List<SingleCrossingPrediction> predictions = new ArrayList<>();
        for (CorridorConfig.Crossing c : crossings) {
            Instant arrival;
            if (level == 3) {
                long delayMs = Math.round(train.knownDelay.minutes * 60000.0);
                arrival = scheduledCrossingTime(timing, c).plusMillis(delayMs);
            } else if (level == 4) {
                long offsetMs = Math.round(train.historical.get(c.number).meanOffsetSeconds * 1000.0);
                arrival = timing.entryTime.plusMillis(offsetMs);
            } else {
                arrival = scheduledCrossingTime(timing, c);
            }

            EtaCalculator.CrossingPredictionResult p = EtaCalculator.timeBasedCrossingPrediction(arrival, now, t);
            String itemConf = (p.etaSeconds != null && p.etaSeconds > 60.0 * 60.0) ? Constants.Confidence.LOW : confidence;

            SingleCrossingPrediction scp = new SingleCrossingPrediction();
            scp.trainNumber = train.trainNumber;
            scp.trainName = train.trainName;
            scp.direction = train.direction;
            scp.mode = train.mode;
            scp.phatakNumber = c.number;
            scp.status = p.status;
            scp.cleared = p.cleared;
            scp.distanceMeters = null;
            scp.etaSeconds = p.etaSeconds;
            scp.predictedArrival = p.predictedArrival;
            scp.predictedClosureStart = p.predictedClosureStart;
            scp.predictedReopen = p.predictedReopen;
            scp.closureDurationSeconds = p.closureDurationSeconds;
            scp.source = source;
            scp.level = level;
            scp.confidence = itemConf;
            scp.effectiveSpeedKmh = null;
            scp.speedBasis = null;
            scp.dataAgeSeconds = obs != null ? (double) Math.round(ageSeconds) : null;
            scp.dataSource = level == 4 ? "HISTORICAL" : "TIMETABLE";
            scp.positional = false;
            scp.isSimulated = train.isSimulated;
            scp.calculatedAt = now;
            predictions.add(scp);
        }

        TrainPredictionResult r = new TrainPredictionResult();
        r.trainNumber = train.trainNumber;
        r.trainName = train.trainName;
        r.direction = train.direction;
        r.mode = train.mode;
        r.source = source;
        r.level = level;
        r.confidence = confidence;
        r.positionChainage = null;
        r.dataAgeSeconds = obs != null ? (double) Math.round(ageSeconds) : null;
        r.effectiveSpeedKmh = null;
        r.stopped = false;
        r.predictions = predictions;
        r.reason = reason;
        r.calculatedAt = now;
        return r;
    }

    private SingleCrossingPrediction unknownCrossing(TrainState train, CorridorConfig.Crossing c, Instant now, String reason) {
        SingleCrossingPrediction p = new SingleCrossingPrediction();
        p.trainNumber = train.trainNumber;
        p.trainName = train.trainName;
        p.direction = train.direction;
        p.mode = train.mode;
        p.phatakNumber = c.number;
        p.status = "UNKNOWN";
        p.source = Constants.PredictionSource.UNKNOWN;
        p.level = 6;
        p.confidence = Constants.Confidence.NONE;
        p.distanceMeters = null;
        p.etaSeconds = null;
        p.positional = false;
        p.calculatedAt = now;
        p.reason = reason;
        return p;
    }

    private TrainPredictionResult unknown(TrainState train, Instant now, String reason) {
        TrainPredictionResult r = new TrainPredictionResult();
        r.trainNumber = train.trainNumber;
        r.trainName = train.trainName;
        r.direction = train.direction;
        r.mode = train.mode;
        r.source = Constants.PredictionSource.UNKNOWN;
        r.level = 6;
        r.confidence = Constants.Confidence.NONE;
        r.positionChainage = null;
        r.dataAgeSeconds = null;
        r.effectiveSpeedKmh = null;
        r.stopped = false;
        r.calculatedAt = now;
        r.reason = reason;

        List<SingleCrossingPrediction> preds = new ArrayList<>();
        for (CorridorConfig.Crossing c : corridor.crossingOrder(train.direction)) {
            preds.add(unknownCrossing(train, c, now, reason));
        }
        r.predictions = preds;
        return r;
    }
}
