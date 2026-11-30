package com.smartcross.engine;

import com.smartcross.config.Constants;
import com.smartcross.config.CorridorConfig;
import com.smartcross.gate.GateStateMachine;
import com.smartcross.gate.GroupedClosureDetector;
import com.smartcross.model.AuditLog;
import com.smartcross.model.GateEvent;
import com.smartcross.model.Phatak;
import com.smartcross.model.PhatakPrediction;
import com.smartcross.prediction.FallbackPredictor;
import com.smartcross.prediction.HistoricalService;
import com.smartcross.prediction.PredictionSmoother;
import com.smartcross.repository.InMemoryStore;
import com.smartcross.services.alert.AlertService;
import com.smartcross.settings.SettingsService;
import com.smartcross.settings.Thresholds;
import com.smartcross.util.TimeUtil;
import com.smartcross.websocket.SocketManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

@Service
public class CorridorEngine {

    private final CorridorConfig corridor;
    private final FallbackPredictor fallbackPredictor;
    private final GroupedClosureDetector groupedClosureDetector;
    private final HistoricalService historicalService;
    private final SettingsService settingsService;
    private final InMemoryStore store;
    private final SocketManager socketManager;
    private final AlertService alertService;

    @Value("${smartcross.engine.engine-tick-seconds:5}")
    private int engineTickSeconds;

    @Value("${smartcross.railradar.api-key:}")
    private String railRadarApiKey;

    private String mode = Constants.Mode.SIMULATION;
    private String runId = UUID.randomUUID().toString().substring(0, 6);
    private final Map<String, FallbackPredictor.TrainState> trains = new ConcurrentHashMap<>();
    private PredictionSmoother smoother = new PredictionSmoother();
    private final GateStateMachine gsm = new GateStateMachine();
    private final Map<Integer, GateStateMachine.CrossingAggregate> aggregates = new ConcurrentHashMap<>();
    private List<GroupedClosureDetector.GroupedAdvisory> advisories = new CopyOnWriteArrayList<>();
    private final Map<String, FallbackPredictor.TrainPredictionResult> lastTrainResults = new ConcurrentHashMap<>();

    private final Set<String> passageMemo = ConcurrentHashMap.newKeySet();
    private final Set<String> horizonMemo = ConcurrentHashMap.newKeySet();
    private final Map<String, PersistMemoEntry> persistMemo = new ConcurrentHashMap<>();

    private long seq = 0;
    private Instant lastEvaluatedAt;
    private ScheduledExecutorService ticker;
    private Supplier<Map<String, Object>> feedStatusProvider = HashMap::new;
    public Map<String, Object> coverage = Map.of("scheduledTrains", 0);

    private static class PersistMemoEntry {
        String status;
        Double eta;
        long at;
        PersistMemoEntry(String status, Double eta, long at) {
            this.status = status;
            this.eta = eta;
            this.at = at;
        }
    }

    public CorridorEngine(CorridorConfig corridor,
                          FallbackPredictor fallbackPredictor,
                          GroupedClosureDetector groupedClosureDetector,
                          HistoricalService historicalService,
                          SettingsService settingsService,
                          InMemoryStore store,
                          @Lazy SocketManager socketManager,
                          @Lazy AlertService alertService) {
        this.corridor = corridor;
        this.fallbackPredictor = fallbackPredictor;
        this.groupedClosureDetector = groupedClosureDetector;
        this.historicalService = historicalService;
        this.settingsService = settingsService;
        this.store = store;
        this.socketManager = socketManager;
        this.alertService = alertService;
    }

    @PostConstruct
    public void init() {
        gsm.reset();
        start();
    }

    public synchronized void start() {
        if (ticker != null && !ticker.isShutdown()) return;
        ticker = Executors.newSingleThreadScheduledExecutor();
        ticker.scheduleAtFixedRate(() -> {
            try {
                evaluate();
            } catch (Exception ignored) {}
        }, engineTickSeconds, engineTickSeconds, TimeUnit.SECONDS);
    }

    public synchronized void stop() {
        if (ticker != null) {
            ticker.shutdown();
            ticker = null;
        }
    }

    public void setFeedStatusProvider(Supplier<Map<String, Object>> provider) {
        this.feedStatusProvider = provider;
    }

    public String getMode() { return mode; }
    public Map<String, FallbackPredictor.TrainState> getTrains() { return trains; }
    public Map<String, FallbackPredictor.TrainPredictionResult> getLastTrainResults() { return lastTrainResults; }
    public List<GroupedClosureDetector.GroupedAdvisory> getAdvisories() { return advisories; }
    public GateStateMachine getGsm() { return gsm; }
    public long getSeq() { return seq; }
    public Instant getLastEvaluatedAt() { return lastEvaluatedAt; }

    public synchronized void setMode(String newMode, String actor, String reason) {
        if (!Constants.Mode.LIVE.equals(newMode) && !Constants.Mode.SIMULATION.equals(newMode)) {
            throw new IllegalArgumentException("Invalid mode " + newMode);
        }
        String previous = this.mode;
        this.mode = newMode;
        this.runId = UUID.randomUUID().toString().substring(0, 6);
        this.trains.clear();
        this.lastTrainResults.clear();
        this.smoother = new PredictionSmoother();
        this.gsm.reset();
        this.aggregates.clear();
        this.advisories.clear();
        this.persistMemo.clear();

        store.deactivatePhatakPredictions(previous, null);

        AuditLog log = new AuditLog();
        log.setCategory("ADMIN_ACTION");
        log.setAction("SET_MODE");
        log.setActor(actor != null ? actor : "system");
        log.setDetails(Map.of("from", previous, "to", newMode, "reason", reason != null ? reason : ""));
        store.saveAuditLog(log);

        evaluate();
        socketManager.emit(Constants.SocketEvents.SYSTEM_STATUS, systemStatus());
    }

    public FallbackPredictor.TrainState upsertTrain(String trainNumber) {
        String n = String.valueOf(trainNumber);
        return trains.computeIfAbsent(n, k -> {
            FallbackPredictor.TrainState state = new FallbackPredictor.TrainState();
            state.trainNumber = k;
            state.mode = this.mode;
            state.isSimulated = Constants.Mode.SIMULATION.equals(this.mode);
            return state;
        });
    }

    public void removeTrain(String trainNumber) {
        String n = String.valueOf(trainNumber);
        trains.remove(n);
        lastTrainResults.remove(n);
        smoother.forgetTrain(mode, n);
        store.deactivatePhatakPredictions(mode, n);
    }

    public static class IngestResult {
        public boolean accepted;
        public String reason;
        public IngestResult(boolean accepted, String reason) {
            this.accepted = accepted;
            this.reason = reason;
        }
    }

    public synchronized IngestResult ingestObservation(String trainNumber, FallbackPredictor.Observation o, String obsMode) {
        if (!this.mode.equals(obsMode)) return new IngestResult(false, "MODE_MISMATCH");
        FallbackPredictor.TrainState train = trains.get(trainNumber);
        if (train == null) return new IngestResult(false, "UNKNOWN_TRAIN");
        if (o.observedAt == null) return new IngestResult(false, "INVALID_TIMESTAMP");

        Thresholds t = settingsService.thresholds();
        if (o.delayMinutes != null && Double.isFinite(o.delayMinutes)) {
            train.knownDelay = new FallbackPredictor.KnownDelay(o.delayMinutes, o.observedAt);
        }

        FallbackPredictor.Observation prev = train.lastObservation;
        if (prev != null && !o.observedAt.isAfter(prev.observedAt)) {
            return new IngestResult(false, "NOT_NEWER");
        }

        if (o.chainage == null || !Double.isFinite(o.chainage)) {
            if (o.speedKmh != null && Double.isFinite(o.speedKmh)) pushSpeed(train, o.speedKmh);
            return new IngestResult(false, "NO_POSITION");
        }

        if (prev != null && prev.chainage != null && Double.isFinite(prev.chainage) && corridor.DIRECTIONS.containsKey(train.direction)) {
            double dt = (o.observedAt.toEpochMilli() - prev.observedAt.toEpochMilli()) / 1000.0;
            int sign = corridor.DIRECTIONS.get(train.direction).sign;
            double ds = (o.chainage - prev.chainage) * sign;
            double implied = dt > 0 ? Math.abs(ds) / dt * 3.6 : Double.POSITIVE_INFINITY;

            if (Math.abs(ds) > 500.0 && implied > t.MAX_TRAIN_SPEED_KMH * 1.5) {
                train.outlierStreak++;
                if (train.outlierStreak < 3) return new IngestResult(false, "OUTLIER");
            }
            if (ds < -200.0) {
                train.reverseStreak++;
                if (train.reverseStreak >= 2) {
                    train.direction = Constants.Direction.PATIALA_TO_DHABLAN.equals(train.direction)
                        ? Constants.Direction.DHABLAN_TO_PATIALA : Constants.Direction.PATIALA_TO_DHABLAN;
                    train.reverseStreak = 0;
                    train.lastStatuses.clear();
                    smoother.forgetTrain(mode, train.trainNumber);
                } else {
                    return new IngestResult(false, "REVERSE_MOVEMENT_UNCONFIRMED");
                }
            } else {
                train.reverseStreak = 0;
            }
        }

        train.outlierStreak = 0;
        if (o.speedKmh != null && Double.isFinite(o.speedKmh)) pushSpeed(train, o.speedKmh);
        train.lastObservation = o;
        evaluate();
        return new IngestResult(true, null);
    }

    private void pushSpeed(FallbackPredictor.TrainState train, double v) {
        train.recentSpeeds.add(v);
        if (train.recentSpeeds.size() > 5) train.recentSpeeds.remove(0);
    }

    private String serviceKey(Instant date) {
        String d = TimeUtil.istDateString(date);
        return Constants.Mode.LIVE.equals(mode) ? d : d + "#" + runId;
    }

    public synchronized void evaluate() {
        Instant now = Instant.now();
        Thresholds t = settingsService.thresholds();
        Map<Integer, List<GateStateMachine.ImpactItem>> itemsByCrossing = new HashMap<>();
        for (CorridorConfig.Crossing c : corridor.CROSSINGS) {
            itemsByCrossing.put(c.number, new ArrayList<>());
        }

        List<String> toRemove = new ArrayList<>();
        List<Runnable> sideEffects = new ArrayList<>();

        for (FallbackPredictor.TrainState train : trains.values()) {
            FallbackPredictor.TrainPredictionResult r = fallbackPredictor.predictTrain(train, now, t);
            for (FallbackPredictor.SingleCrossingPrediction p : r.predictions) {
                if ("APPROACHING".equals(p.status) && p.etaSeconds != null && Double.isFinite(p.etaSeconds)) {
                    PredictionSmoother.SmoothResult s = smoother.smooth(mode, train.trainNumber, p.phatakNumber, p.etaSeconds, p.source, now);
                    if (Math.abs(s.adjustedBy) > 0.001) {
                        long shiftMs = Math.round(s.adjustedBy * 1000.0);
                        p.rawEtaSeconds = p.etaSeconds;
                        p.etaSeconds = s.etaSeconds;
                        if (p.predictedArrival != null) p.predictedArrival = p.predictedArrival.plusMillis(shiftMs);
                        if (p.predictedClosureStart != null) p.predictedClosureStart = p.predictedClosureStart.plusMillis(shiftMs);
                        if (p.predictedReopen != null) p.predictedReopen = p.predictedReopen.plusMillis(shiftMs);
                    }
                }
                p.isSimulated = Constants.Mode.SIMULATION.equals(mode);
                GateStateMachine.ImpactResult impact = GateStateMachine.trainImpact(p, t);
                if ("APPROACHING".equals(p.status) && p.etaSeconds != null && p.etaSeconds > t.PREDICTION_LOOKAHEAD_MINUTES * 60.0) {
                    impact = new GateStateMachine.ImpactResult(Constants.GateStatus.OPEN, "Train " + p.trainNumber + " beyond look-ahead window");
                }
                p.impact = impact.state;
                itemsByCrossing.get(p.phatakNumber).add(new GateStateMachine.ImpactItem(p, impact));
                trackPassageAndHorizons(train, p, t, now, sideEffects);
            }
            lastTrainResults.put(train.trainNumber, r);

            if (isFinished(train, r, now, t)) {
                if (train.finishedAt == null) train.finishedAt = now;
                else if (now.toEpochMilli() - train.finishedAt.toEpochMilli() > 60000L) toRemove.add(train.trainNumber);
            } else {
                train.finishedAt = null;
            }
        }

        List<GateTransitionEntry> transitions = new ArrayList<>();
        for (CorridorConfig.Crossing c : corridor.CROSSINGS) {
            List<GateStateMachine.ImpactItem> items = itemsByCrossing.get(c.number);
            GateStateMachine.CrossingAggregate agg;
            if (!items.isEmpty()) {
                agg = GateStateMachine.aggregateCrossing(items, t);
            } else {
                agg = new GateStateMachine.CrossingAggregate(
                    Constants.GateStatus.OPEN,
                    Constants.Mode.SIMULATION.equals(mode) ? "No simulated train approaching" : "No monitored train expected within " + (int)t.PREDICTION_LOOKAHEAD_MINUTES + " min",
                    null,
                    Collections.emptyList()
                );
            }
            aggregates.put(c.number, agg);
            GateStateMachine.Transition tr = gsm.apply(c.number, agg, now, t);
            if (tr != null) transitions.add(new GateTransitionEntry(tr, agg));
        }

        List<GroupedClosureDetector.GroupedAdvisory> advList = groupedClosureDetector.detectGroupedClosures(itemsByCrossing, t);
        List<GroupedClosureDetector.GroupedAdvisory> newAdv = new ArrayList<>();
        for (var a : advList) {
            if (advisories.stream().noneMatch(b -> b.id.equals(a.id))) newAdv.add(a);
        }
        this.advisories = advList;

        for (String n : toRemove) removeTrain(n);
        this.lastEvaluatedAt = now;
        this.seq++;

        for (GateTransitionEntry entry : transitions) {
            handleTransition(entry.tr, entry.agg, t);
        }
        for (var adv : newAdv) {
            if (alertService != null) alertService.onGroupedAdvisory(adv, (int) t.ALERT_COOLDOWN_SECONDS);
        }

        for (Runnable effect : sideEffects) {
            try { effect.run(); } catch (Exception ignored) {}
        }
        persistPredictions(now);

        socketManager.emit(Constants.SocketEvents.SNAPSHOT, snapshot());
    }

    private static class GateTransitionEntry {
        GateStateMachine.Transition tr;
        GateStateMachine.CrossingAggregate agg;
        GateTransitionEntry(GateStateMachine.Transition tr, GateStateMachine.CrossingAggregate agg) {
            this.tr = tr;
            this.agg = agg;
        }
    }

    private boolean isFinished(FallbackPredictor.TrainState train, FallbackPredictor.TrainPredictionResult r, Instant now, Thresholds t) {
        if (r.predictions.isEmpty()) return false;
        boolean allCleared = r.predictions.stream().allMatch(p -> "PASSED".equals(p.status) && (p.cleared || !p.positional));
        if (!allCleared) return false;
        if (train.isSimulated) return true;
        if (train.timing != null) {
            return now.toEpochMilli() - train.timing.exitTime.toEpochMilli() > 10 * 60000L || r.level <= 2;
        }
        return true;
    }

    private void trackPassageAndHorizons(FallbackPredictor.TrainState train, FallbackPredictor.SingleCrossingPrediction p, Thresholds t, Instant now, List<Runnable> ops) {
        String key = train.trainNumber + ":" + p.phatakNumber;
        String prevStatus = train.lastStatuses.get(p.phatakNumber);
        train.lastStatuses.put(p.phatakNumber, p.status);

        if (p.positional && ("AT_CROSSING".equals(p.status) || "PASSED".equals(p.status)) && "APPROACHING".equals(prevStatus) &&
            p.dataAgeSeconds != null && p.dataAgeSeconds <= t.STALE_DATA_THRESHOLD_SECONDS) {
            String sk = serviceKey(p.predictedArrival != null ? p.predictedArrival : now);
            String memo = mode + ":" + sk + ":" + key;
            if (passageMemo.add(memo)) {
                ops.add(() -> {
                    HistoricalService.PassageRecord rec = new HistoricalService.PassageRecord();
                    rec.mode = mode;
                    rec.serviceDate = sk;
                    rec.trainNumber = train.trainNumber;
                    rec.phatakNumber = p.phatakNumber;
                    rec.direction = train.direction;
                    rec.observedArrival = p.predictedArrival != null ? p.predictedArrival : now;
                    rec.speedKmh = train.lastObservation != null && train.lastObservation.speedKmh != null ? train.lastObservation.speedKmh : p.effectiveSpeedKmh;
                    rec.delayMinutes = train.knownDelay != null ? train.knownDelay.minutes : null;
                    rec.scheduledEntryTime = train.timing != null && !train.timing.synthetic ? train.timing.entryTime : null;
                    rec.closureSeconds = p.closureDurationSeconds;
                    historicalService.recordPassage(rec);
                });
            }
        }

        if ("APPROACHING".equals(p.status) && p.etaSeconds != null && Double.isFinite(p.etaSeconds) && !"UNKNOWN".equals(p.source)) {
            for (int h : HistoricalService.HORIZONS_MIN) {
                if (p.etaSeconds <= h * 60.0 && p.etaSeconds > h * 60.0 - 90.0) {
                    String sk = serviceKey(p.predictedArrival != null ? p.predictedArrival : now);
                    String memo = mode + ":" + sk + ":" + key + ":" + h;
                    if (horizonMemo.add(memo)) {
                        ops.add(() -> historicalService.logPrediction(mode, sk, train.trainNumber, p.phatakNumber, h, p.source, p.confidence, p.predictedArrival));
                    }
                }
            }
        }
        if (passageMemo.size() > 5000) passageMemo.clear();
        if (horizonMemo.size() > 20000) horizonMemo.clear();
    }

    private void handleTransition(GateStateMachine.Transition tr, GateStateMachine.CrossingAggregate agg, Thresholds t) {
        GateEvent ge = new GateEvent();
        ge.setMode(this.mode);
        ge.setPhatakNumber(tr.phatakNumber);
        ge.setPreviousStatus(tr.previousStatus);
        ge.setNewStatus(tr.newStatus);
        ge.setTrainNumber(tr.trainNumber);
        ge.setSource(tr.source);
        ge.setConfidence(tr.confidence);
        ge.setReason(tr.reason);
        ge.setPreviousStateDurationSeconds(tr.previousStateDurationSeconds);
        ge.setTimestamp(tr.timestamp);
        store.saveGateEvent(ge);

        Phatak phatak = store.findPhatakByNumber(tr.phatakNumber);
        if (phatak != null) {
            phatak.setCurrentStatus(tr.newStatus);
            phatak.setStatusMode(this.mode);
            phatak.setStatusReason(tr.reason);
            phatak.setActiveTrainNumber(tr.trainNumber);
            phatak.setStatusUpdatedAt(tr.timestamp);
            store.savePhatak(phatak);
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("phatakNumber", tr.phatakNumber);
        payload.put("previousStatus", tr.previousStatus);
        payload.put("newStatus", tr.newStatus);
        payload.put("reason", tr.reason);
        payload.put("trainNumber", tr.trainNumber);
        payload.put("source", tr.source);
        payload.put("confidence", tr.confidence);
        payload.put("previousStateDurationSeconds", tr.previousStateDurationSeconds);
        payload.put("timestamp", tr.timestamp);
        payload.put("mode", this.mode);
        payload.put("isPrediction", true);

        socketManager.emit(Constants.SocketEvents.GATE_STATUS_CHANGE, payload);
        if (alertService != null) {
            alertService.onTransition(tr, this.mode, agg.controlling, (int) t.ALERT_COOLDOWN_SECONDS);
        }
    }

    private void persistPredictions(Instant now) {
        for (Map.Entry<String, FallbackPredictor.TrainPredictionResult> entry : lastTrainResults.entrySet()) {
            String tn = entry.getKey();
            for (FallbackPredictor.SingleCrossingPrediction p : entry.getValue().predictions) {
                if ("UNKNOWN".equals(p.status) && p.predictedArrival == null) continue;
                String k = tn + ":" + p.phatakNumber;
                PersistMemoEntry last = persistMemo.get(k);
                boolean changed = last == null || !last.status.equals(p.status) ||
                    Math.abs((last.eta != null ? last.eta : 0.0) - (p.etaSeconds != null ? p.etaSeconds : 0.0)) > 30.0 ||
                    now.toEpochMilli() - last.at > 30000L;
                if (!changed) continue;

                persistMemo.put(k, new PersistMemoEntry(p.status, p.etaSeconds, now.toEpochMilli()));

                PhatakPrediction pred = new PhatakPrediction();
                pred.setMode(this.mode);
                pred.setTrainNumber(tn);
                pred.setTrainName(p.trainName);
                pred.setPhatakNumber(p.phatakNumber);
                pred.setDirection(corridor.DIRECTIONS.containsKey(p.direction) ? p.direction : Constants.Direction.UNKNOWN);
                pred.setSource(p.source);
                pred.setConfidence(p.confidence);
                pred.setStatus(p.status);
                pred.setDistanceMeters(p.distanceMeters);
                pred.setEtaSeconds(p.etaSeconds);
                pred.setPredictedArrival(p.predictedArrival);
                pred.setPredictedClosureStart(p.predictedClosureStart);
                pred.setPredictedReopen(p.predictedReopen);
                pred.setClosureDurationSeconds(p.closureDurationSeconds);
                pred.setEffectiveSpeedKmh(p.effectiveSpeedKmh);
                pred.setDataAgeSeconds(p.dataAgeSeconds);
                pred.setActive(!("PASSED".equals(p.status) && p.cleared));
                pred.setCalculatedAt(now);
                store.savePhatakPrediction(pred);
            }
        }
    }

    public Map<String, Object> predictionView(FallbackPredictor.SingleCrossingPrediction p) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("trainNumber", p.trainNumber);
        map.put("trainName", p.trainName);
        map.put("direction", p.direction);
        map.put("phatakNumber", p.phatakNumber);
        map.put("status", p.status);
        map.put("impact", p.impact);
        map.put("source", p.source);
        map.put("level", p.level);
        map.put("confidence", p.confidence);
        map.put("distanceMeters", p.distanceMeters);
        map.put("etaSeconds", p.etaSeconds);
        map.put("predictedArrival", p.predictedArrival);
        map.put("predictedClosureStart", p.predictedClosureStart);
        map.put("predictedReopen", p.predictedReopen);
        map.put("closureDurationSeconds", p.closureDurationSeconds);
        map.put("effectiveSpeedKmh", p.effectiveSpeedKmh);
        map.put("dataAgeSeconds", p.dataAgeSeconds);
        map.put("dataSource", p.dataSource);
        map.put("isSimulated", p.isSimulated);
        map.put("calculatedAt", p.calculatedAt);
        return map;
    }

    public Map<String, Object> crossingView(CorridorConfig.Crossing c) {
        GateStateMachine.CrossingAggregate agg = aggregates.get(c.number);
        GateStateMachine.GateStatusInfo st = gsm.get(c.number);

        List<Map<String, Object>> preds = new ArrayList<>();
        if (agg != null && agg.contributors != null) {
            for (GateStateMachine.ImpactItem item : agg.contributors) {
                if ("PASSED".equals(item.prediction.status) && "OPEN".equals(item.prediction.impact)) continue;
                preds.add(predictionView(item.prediction));
            }
        }
        preds.sort(Comparator.comparingDouble(a -> a.get("etaSeconds") != null ? ((Number)a.get("etaSeconds")).doubleValue() : 1e9));

        Map<String, Object> controlling = (agg != null && agg.controlling != null) ? predictionView(agg.controlling) : null;

        Map<String, Object> map = new LinkedHashMap<>();
        map.put("number", c.number);
        map.put("name", c.name);
        map.put("coordinates", c.coordinates);
        map.put("group", c.group);
        map.put("chainageMeters", c.chainage);
        map.put("state", st.state);
        map.put("stateSince", st.since);
        map.put("pendingState", st.pendingState);
        map.put("reason", agg != null ? agg.reason : "Not evaluated yet");
        map.put("controlling", controlling);
        map.put("predictions", preds);
        map.put("isPrediction", true);
        map.put("mode", this.mode);
        return map;
    }

    public Map<String, Object> trainView(FallbackPredictor.TrainState train) {
        FallbackPredictor.TrainPredictionResult r = lastTrainResults.get(train.trainNumber);
        Thresholds t = settingsService.thresholds();
        FallbackPredictor.Observation obs = train.lastObservation;
        boolean positional = r != null && r.positionChainage != null && Double.isFinite(r.positionChainage);

        FallbackPredictor.SingleCrossingPrediction next = null;
        if (r != null) {
            next = r.predictions.stream()
                .filter(p -> "APPROACHING".equals(p.status))
                .min(Comparator.comparingDouble(p -> p.etaSeconds != null ? p.etaSeconds : Double.POSITIVE_INFINITY))
                .orElse(null);
        }

        String corridorStatus = "UNKNOWN";
        if (positional && corridor.DIRECTIONS.containsKey(train.direction)) {
            CorridorConfig.CorridorEnds ends = corridor.corridorEnds(train.direction);
            double toEntry = corridor.distanceAhead(r.positionChainage, ends.entry, train.direction);
            double toExit = corridor.distanceAhead(r.positionChainage, ends.exit, train.direction);
            corridorStatus = toEntry > 0 ? "APPROACHING_CORRIDOR" : toExit >= 0 ? "IN_CORRIDOR" : "LEFT_CORRIDOR";
        } else if (train.timing != null) {
            double delayMs = train.knownDelay != null ? train.knownDelay.minutes * 60000.0 : 0.0;
            Instant now = Instant.now();
            if (now.toEpochMilli() < train.timing.entryTime.toEpochMilli() + delayMs) corridorStatus = "SCHEDULED";
            else if (now.toEpochMilli() <= train.timing.exitTime.toEpochMilli() + delayMs) corridorStatus = "EXPECTED_IN_CORRIDOR";
            else corridorStatus = "EXPECTED_DEPARTED";
        }

        Map<String, Object> map = new LinkedHashMap<>();
        map.put("trainNumber", train.trainNumber);
        map.put("trainName", train.trainName);
        map.put("direction", train.direction);
        map.put("mode", this.mode);
        map.put("isSimulated", train.isSimulated);
        map.put("source", r != null ? r.source : "UNKNOWN");
        map.put("level", r != null ? r.level : 6);
        map.put("confidence", r != null ? r.confidence : "NONE");
        map.put("reason", r != null ? r.reason : "Not evaluated yet");
        map.put("positionChainage", positional ? r.positionChainage : null);
        map.put("coordinates", positional ? corridor.pointAtChainage(r.positionChainage) : null);
        map.put("heading", positional && corridor.DIRECTIONS.containsKey(train.direction)
            ? Math.round(corridor.headingAtChainage(r.positionChainage, train.direction)) : null);
        map.put("measuredSpeedKmh", obs != null ? obs.speedKmh : null);
        map.put("effectiveSpeedKmh", r != null ? r.effectiveSpeedKmh : null);
        map.put("stopped", r != null && r.stopped);
        map.put("delayMinutes", train.knownDelay != null ? train.knownDelay.minutes : null);
        map.put("dataAgeSeconds", r != null ? r.dataAgeSeconds : null);
        map.put("isStale", obs != null ? (System.currentTimeMillis() - obs.observedAt.toEpochMilli()) / 1000.0 > t.STALE_DATA_THRESHOLD_SECONDS : true);
        map.put("observedAt", obs != null ? obs.observedAt : null);
        map.put("positionMethod", obs != null ? obs.positionMethod : null);
        map.put("dataSource", obs != null ? obs.dataSource : (train.timing != null ? "TIMETABLE" : "NONE"));
        map.put("corridorStatus", corridorStatus);

        if (next != null) {
            map.put("nextCrossing", Map.of(
                "phatakNumber", next.phatakNumber,
                "etaSeconds", next.etaSeconds,
                "distanceMeters", next.distanceMeters != null ? next.distanceMeters : 0,
                "predictedArrival", next.predictedArrival != null ? next.predictedArrival : Instant.now()
            ));
        } else {
            map.put("nextCrossing", null);
        }

        map.put("scheduledEntry", train.timing != null ? train.timing.entryTime : null);
        map.put("scheduledExit", train.timing != null ? train.timing.exitTime : null);
        map.put("scheduleSource", train.meta.getOrDefault("scheduleSource", train.isSimulated ? "SIMULATION" : null));
        map.put("currentStation", obs != null ? obs.currentStationCode : null);
        return map;
    }

    public Map<String, Object> snapshot() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("seq", seq);
        map.put("mode", mode);
        map.put("generatedAt", lastEvaluatedAt != null ? lastEvaluatedAt : Instant.now());

        List<Map<String, Object>> crossingList = new ArrayList<>();
        for (CorridorConfig.Crossing c : corridor.CROSSINGS) {
            crossingList.add(crossingView(c));
        }
        map.put("crossings", crossingList);

        List<Map<String, Object>> trainList = new ArrayList<>();
        for (FallbackPredictor.TrainState t : trains.values()) {
            trainList.add(trainView(t));
        }
        map.put("trains", trainList);
        map.put("groups", advisories);
        map.put("system", systemStatus());
        return map;
    }

    public Map<String, Object> systemStatus() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("mode", mode);
        map.put("liveAvailable", railRadarApiKey != null && !railRadarApiKey.isBlank() && !railRadarApiKey.contains("change-me"));
        map.put("lastEvaluatedAt", lastEvaluatedAt);
        map.put("trackedTrains", trains.size());
        map.put("coverage", coverage);
        map.put("feed", feedStatusProvider.get());
        map.put("disclaimer", "Crossing states are software predictions from train data, not physical gate sensor readings. " +
            "Only monitored passenger trains are covered; unscheduled/freight trains are not predicted.");
        return map;
    }
}
