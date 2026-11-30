package com.smartcross.simulation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartcross.config.Constants;
import com.smartcross.config.CorridorConfig;
import com.smartcross.engine.CorridorEngine;
import com.smartcross.gis.PositionResolver;
import com.smartcross.model.TrainSchedule;
import com.smartcross.prediction.FallbackPredictor;
import com.smartcross.railradar.MockRailRadarProvider;
import com.smartcross.railradar.TrainDataNormalizer;
import com.smartcross.railradar.TrainScheduleService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

@Service
public class SimulationEngine {

    public static final double ACCEL_MPS2 = 0.4;
    public static final double DECEL_MPS2 = 0.8;
    public static final int MAX_TRAINS = 8;

    public static class SimTrain {
        public String id;
        public String trainNumber;
        public String baseTrainNumber;
        public String trainName;
        public String direction;
        public double chainage;
        public double speedKmh;
        public double targetSpeedKmh;
        public Instant holdUntil;
        public double delayMinutes;
        public Instant signalLossAt;
        public boolean signalLost;
        public Instant lastSignalAt;
        public double lastSignalChainage;
        public double lastSignalSpeed;
        public Instant createdAt;
        public boolean finished;
        public Instant finishedAt;
    }

    public static class ScenarioSpec {
        public String label;
        public List<Map<String, Object>> trains;

        public ScenarioSpec(String label, List<Map<String, Object>> trains) {
            this.label = label;
            this.trains = trains;
        }
    }

    public static final Map<String, ScenarioSpec> SCENARIOS = new LinkedHashMap<>();
    static {
        SCENARIOS.put("single-pta-dbn", new ScenarioSpec("Single train Patiala → Dhablan", List.of(
            Map.of("trainNumber", "14736", "direction", "PATIALA_TO_DHABLAN", "speedKmh", 60.0, "start", Map.of("type", "BEFORE_ENTRY", "meters", 3000.0))
        )));
        SCENARIOS.put("single-dbn-pta", new ScenarioSpec("Single train Dhablan → Patiala", List.of(
            Map.of("trainNumber", "14508", "direction", "DHABLAN_TO_PATIALA", "speedKmh", 60.0, "start", Map.of("type", "BEFORE_ENTRY", "meters", 2000.0))
        )));
        SCENARIOS.put("grouped-closure-b", new ScenarioSpec("Grouped closure: Group B (23 & 24) then Group A", List.of(
            Map.of("trainNumber", "54552", "direction", "DHABLAN_TO_PATIALA", "speedKmh", 45.0, "start", Map.of("type", "CHAINAGE", "meters", 7000.0))
        )));
        SCENARIOS.put("opposing-trains", new ScenarioSpec("Two trains in opposite directions", List.of(
            Map.of("trainNumber", "14736", "direction", "PATIALA_TO_DHABLAN", "speedKmh", 55.0, "start", Map.of("type", "BEFORE_ENTRY", "meters", 1500.0)),
            Map.of("trainNumber", "14815", "direction", "DHABLAN_TO_PATIALA", "speedKmh", 65.0, "start", Map.of("type", "CHAINAGE", "meters", 9000.0))
        )));
        SCENARIOS.put("back-to-back", new ScenarioSpec("Back-to-back trains (same direction)", List.of(
            Map.of("trainNumber", "54551", "direction", "PATIALA_TO_DHABLAN", "speedKmh", 50.0, "start", Map.of("type", "BEFORE_ENTRY", "meters", 1000.0)),
            Map.of("trainNumber", "14816", "direction", "PATIALA_TO_DHABLAN", "speedKmh", 70.0, "start", Map.of("type", "BEFORE_ENTRY", "meters", 4500.0))
        )));
        SCENARIOS.put("delayed-departure", new ScenarioSpec("Train held at Patiala (simulated 4 min delay)", List.of(
            Map.of("trainNumber", "14507", "direction", "PATIALA_TO_DHABLAN", "speedKmh", 50.0, "holdMinutes", 4.0, "delayMinutes", 4.0, "start", Map.of("type", "ENTRY_STATION"))
        )));
        SCENARIOS.put("gps-dropout", new ScenarioSpec("Live position lost mid-corridor (dead reckoning)", List.of(
            Map.of("trainNumber", "14526", "direction", "DHABLAN_TO_PATIALA", "speedKmh", 55.0, "start", Map.of("type", "BEFORE_ENTRY", "meters", 1000.0), "signalLossAfterSeconds", 90.0)
        )));
    }

    private final CorridorConfig corridor;
    private final MockRailRadarProvider mockProvider;
    private final TrainDataNormalizer normalizer;
    private final PositionResolver positionResolver;
    private final TrainScheduleService scheduleService;
    private final CorridorEngine engine;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Value("${smartcross.engine.simulation-tick-ms:1000}")
    private long tickMs;

    private final Map<String, SimTrain> trains = new ConcurrentHashMap<>();
    private ScheduledExecutorService scheduler;
    private ScheduledFuture<?> scheduledTask;
    private volatile Instant startedAt;
    private volatile Instant lastTickAt;
    private int idSeq = 0;

    public SimulationEngine(CorridorConfig corridor,
                            MockRailRadarProvider mockProvider,
                            TrainDataNormalizer normalizer,
                            PositionResolver positionResolver,
                            TrainScheduleService scheduleService,
                            @Lazy CorridorEngine engine) {
        this.corridor = corridor;
        this.mockProvider = mockProvider;
        this.normalizer = normalizer;
        this.positionResolver = positionResolver;
        this.scheduleService = scheduleService;
        this.engine = engine;
    }

    public boolean isRunning() {
        return scheduledTask != null && !scheduledTask.isCancelled();
    }

    public Map<String, SimTrain> getTrains() {
        return trains;
    }

    public double startChainage(String direction, Map<String, Object> start) {
        CorridorConfig.CorridorEnds ends = corridor.corridorEnds(direction);
        int sign = corridor.DIRECTIONS.get(direction).sign;
        String type = start != null && start.containsKey("type") ? String.valueOf(start.get("type")) : "BEFORE_ENTRY";

        switch (type) {
            case "ENTRY_STATION":
                return ends.entry;
            case "CHAINAGE": {
                double m = Double.parseDouble(String.valueOf(start.get("meters")));
                return m;
            }
            case "BEFORE_CROSSING": {
                int phatak = Integer.parseInt(String.valueOf(start.get("phatakNumber")));
                CorridorConfig.Crossing c = corridor.getCrossing(phatak);
                if (c == null) throw new IllegalArgumentException("Unknown phatakNumber for start position");
                double m = start.containsKey("meters") ? Double.parseDouble(String.valueOf(start.get("meters"))) : 2000.0;
                return c.chainage - sign * m;
            }
            case "BEFORE_ENTRY":
            default: {
                double m = start != null && start.containsKey("meters") ? Double.parseDouble(String.valueOf(start.get("meters"))) : 3000.0;
                return ends.entry - sign * m;
            }
        }
    }

    public synchronized Map<String, Object> addTrain(Map<String, Object> spec) {
        if (trains.size() >= MAX_TRAINS) throw new IllegalArgumentException("At most " + MAX_TRAINS + " simulated trains");

        String dir = String.valueOf(spec.get("direction"));
        if (!corridor.DIRECTIONS.containsKey(dir)) throw new IllegalArgumentException("direction must be PATIALA_TO_DHABLAN or DHABLAN_TO_PATIALA");

        double speed = spec.containsKey("speedKmh") ? Double.parseDouble(String.valueOf(spec.get("speedKmh"))) : 50.0;
        double delay = spec.containsKey("delayMinutes") ? Double.parseDouble(String.valueOf(spec.get("delayMinutes"))) : 0.0;
        double hold = spec.containsKey("holdMinutes") ? Double.parseDouble(String.valueOf(spec.get("holdMinutes"))) : 0.0;

        String number = spec.containsKey("trainNumber") && spec.get("trainNumber") != null && !String.valueOf(spec.get("trainNumber")).isBlank()
            ? String.valueOf(spec.get("trainNumber")).trim() : "9" + String.format("%04d", ++idSeq);

        Double loss = spec.containsKey("signalLossAfterSeconds") && spec.get("signalLossAfterSeconds") != null
            ? Double.parseDouble(String.valueOf(spec.get("signalLossAfterSeconds"))) : null;

        String simNumber = "SIM-" + number;
        if (trains.containsKey(simNumber)) throw new IllegalArgumentException(simNumber + " is already running");

        if (!Constants.Mode.SIMULATION.equals(engine.getMode())) {
            engine.setMode(Constants.Mode.SIMULATION, "simulation", "Simulation started");
        }

        Instant now = Instant.now();
        Map<String, Object> startMap = spec.containsKey("start") && spec.get("start") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        double chainage = startChainage(dir, startMap);

        TrainSchedule known = scheduleService.bundledSchedule(number);
        String name = spec.containsKey("trainName") && spec.get("trainName") != null ? String.valueOf(spec.get("trainName")) :
            (known != null ? known.getTrainName() : "Simulated train " + number);

        SimTrain sim = new SimTrain();
        sim.id = simNumber;
        sim.trainNumber = simNumber;
        sim.baseTrainNumber = number;
        sim.trainName = name + " (simulated)";
        sim.direction = dir;
        sim.chainage = chainage;
        sim.speedKmh = hold > 0 ? 0.0 : speed;
        sim.targetSpeedKmh = speed;
        sim.holdUntil = hold > 0 ? now.plusMillis((long)(hold * 60000.0)) : null;
        sim.delayMinutes = delay;
        sim.signalLossAt = loss != null ? now.plusMillis((long)(loss * 1000.0)) : null;
        sim.signalLost = false;
        sim.lastSignalAt = null;
        sim.lastSignalChainage = chainage;
        sim.lastSignalSpeed = speed;
        sim.createdAt = now;
        sim.finished = false;

        trains.put(simNumber, sim);

        CorridorConfig.CorridorEnds ends = corridor.corridorEnds(dir);
        double nominal = (Math.max(speed, 20.0) * 1000.0) / 3600.0;
        double toEntry = corridor.distanceAhead(chainage, ends.entry, dir);
        long entryDelaySec = Math.round(hold * 60.0 + Math.max(0.0, toEntry) / nominal - delay * 60.0);
        Instant entryTime = now.plusMillis(entryDelaySec * 1000L);
        Instant exitTime = entryTime.plusMillis((long) Math.round((corridor.CORRIDOR_LENGTH_M / nominal) * 1000.0));
        PositionResolver.KmPosts posts = mockProvider.kmPosts(dir);

        FallbackPredictor.CorridorTiming timing = new FallbackPredictor.CorridorTiming();
        timing.direction = dir;
        timing.synthetic = true;
        timing.entryTime = entryTime;
        timing.exitTime = exitTime;
        timing.ptaKm = posts.ptaKm;
        timing.dbnKm = posts.dbnKm;
        timing.ptaDeparture = "PATIALA_TO_DHABLAN".equals(dir) ? entryTime : null;
        timing.dbnDeparture = "DHABLAN_TO_PATIALA".equals(dir) ? entryTime : null;
        timing.entryCode = corridor.DIRECTIONS.get(dir).from;
        timing.exitCode = corridor.DIRECTIONS.get(dir).to;

        FallbackPredictor.TrainState state = engine.upsertTrain(simNumber);
        state.trainName = sim.trainName;
        state.direction = dir;
        state.isSimulated = true;
        state.timing = timing;
        state.meta.put("scheduleSource", "SIMULATION_SYNTHETIC");

        ensureTimer();
        publish(sim, now);
        return view(sim);
    }

    public synchronized Map<String, Object> startScenario(String name) {
        ScenarioSpec sc = SCENARIOS.get(name);
        if (sc == null) throw new IllegalArgumentException("Unknown scenario " + name);
        reset();
        List<Map<String, Object>> added = new ArrayList<>();
        for (Map<String, Object> spec : sc.trains) {
            added.add(addTrain(spec));
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("scenario", name);
        res.put("label", sc.label);
        res.put("trains", added);
        return res;
    }

    public synchronized Map<String, Object> updateTrain(String id, Map<String, Object> patch) {
        SimTrain sim = trains.get(id);
        if (sim == null) throw new NoSuchElementException("Simulated train " + id + " not found");

        if (patch.containsKey("speedKmh")) {
            double s = Double.parseDouble(String.valueOf(patch.get("speedKmh")));
            if (s < 0.0 || s > 130.0) throw new IllegalArgumentException("speedKmh must be 0-130");
            sim.targetSpeedKmh = s;
            if (s > 0) sim.holdUntil = null;
        }
        if (patch.containsKey("delayMinutes")) {
            double d = Double.parseDouble(String.valueOf(patch.get("delayMinutes")));
            if (d < -60.0 || d > 600.0) throw new IllegalArgumentException("delayMinutes must be -60..600");
            sim.delayMinutes = d;
        }
        if (patch.containsKey("signalLost")) {
            sim.signalLost = Boolean.parseBoolean(String.valueOf(patch.get("signalLost")));
            sim.signalLossAt = null;
            if (sim.signalLost) {
                sim.lastSignalAt = Instant.now();
                sim.lastSignalChainage = sim.chainage;
                sim.lastSignalSpeed = sim.speedKmh;
            }
        }
        return view(sim);
    }

    public synchronized void removeTrain(String id) {
        SimTrain sim = trains.remove(id);
        if (sim == null) throw new NoSuchElementException("Simulated train " + id + " not found");
        engine.removeTrain(id);
        if (trains.isEmpty()) stopTimer();
    }

    private synchronized void ensureTimer() {
        if (scheduler == null || scheduler.isShutdown()) {
            scheduler = Executors.newSingleThreadScheduledExecutor();
        }
        if (scheduledTask == null || scheduledTask.isCancelled()) {
            startedAt = (startedAt != null) ? startedAt : Instant.now();
            lastTickAt = Instant.now();
            scheduledTask = scheduler.scheduleAtFixedRate(this::tick, tickMs, tickMs, TimeUnit.MILLISECONDS);
        }
    }

    private synchronized void stopTimer() {
        if (scheduledTask != null) {
            scheduledTask.cancel(false);
            scheduledTask = null;
        }
    }

    public void stop() {
        stopTimer();
    }

    public void resume() {
        if (!trains.isEmpty()) ensureTimer();
    }

    public synchronized void reset() {
        stopTimer();
        for (String id : trains.keySet()) {
            engine.removeTrain(id);
        }
        trains.clear();
        startedAt = null;
        if (Constants.Mode.SIMULATION.equals(engine.getMode())) {
            engine.evaluate();
        }
    }

    public synchronized void tick() {
        Instant now = Instant.now();
        double dt = Math.min(10.0, Math.max(0.0, (now.toEpochMilli() - (lastTickAt != null ? lastTickAt.toEpochMilli() : now.toEpochMilli())) / 1000.0));
        lastTickAt = now;

        if (!Constants.Mode.SIMULATION.equals(engine.getMode())) {
            stopTimer();
            return;
        }

        for (SimTrain sim : trains.values()) {
            advance(sim, dt, now);
            publish(sim, now);
        }

        trains.entrySet().removeIf(e -> e.getValue().finished && e.getValue().finishedAt != null &&
            now.toEpochMilli() - e.getValue().finishedAt.toEpochMilli() > 60000L);

        if (trains.isEmpty()) stopTimer();
    }

    private void advance(SimTrain sim, double dt, Instant now) {
        if (sim.holdUntil != null && now.isBefore(sim.holdUntil)) {
            sim.speedKmh = 0.0;
            return;
        }
        sim.holdUntil = null;
        double v = (sim.speedKmh * 1000.0) / 3600.0;
        double target = (sim.targetSpeedKmh * 1000.0) / 3600.0;
        double nv = v;
        if (target > v) nv = Math.min(target, v + ACCEL_MPS2 * dt);
        else if (target < v) nv = Math.max(target, v - DECEL_MPS2 * dt);

        int sign = corridor.DIRECTIONS.get(sim.direction).sign;
        sim.chainage += sign * ((v + nv) / 2.0) * dt;
        sim.speedKmh = (nv * 3600.0) / 1000.0;

        if (sim.signalLossAt != null && !now.isBefore(sim.signalLossAt) && !sim.signalLost) {
            sim.signalLost = true;
            sim.lastSignalAt = now;
            sim.lastSignalChainage = sim.chainage;
            sim.lastSignalSpeed = sim.speedKmh;
        }

        double exit = corridor.corridorEnds(sim.direction).exit;
        if (!sim.finished && corridor.distanceAhead(sim.chainage, exit, sim.direction) < -2500.0) {
            sim.finished = true;
            sim.finishedAt = now;
        }
    }

    private void publish(SimTrain sim, Instant now) {
        if (!Constants.Mode.SIMULATION.equals(engine.getMode()) || !engine.getTrains().containsKey(sim.trainNumber)) return;
        Map<String, Object> bodyMap = mockProvider.buildLivePayload(sim, now);
        var bodyNode = objectMapper.valueToTree(bodyMap);

        TrainDataNormalizer.NormalizedLiveStatus norm = normalizer.normalizeLiveStatus(bodyNode, sim.trainNumber, now);
        if (!norm.ok) return;

        PositionResolver.ObservationInput input = new PositionResolver.ObservationInput();
        input.gps = norm.gps;
        input.route = norm.route;
        input.distanceFromOriginKm = norm.distanceFromOriginKm;
        input.atStation = norm.atStation;
        input.currentStationCode = norm.currentStationCode;

        PositionResolver.ChainageResolution pos = positionResolver.resolveChainage(input, mockProvider.kmPosts(sim.direction));

        FallbackPredictor.Observation obs = new FallbackPredictor.Observation();
        obs.chainage = pos.chainage;
        obs.speedKmh = norm.speedKmh;
        obs.observedAt = norm.observedAt;
        obs.delayMinutes = norm.delayMinutes;
        obs.atStation = norm.atStation;
        obs.currentStationCode = norm.currentStationCode;
        obs.positionMethod = pos.method;
        obs.dataSource = "SIMULATION";

        engine.ingestObservation(sim.trainNumber, obs, Constants.Mode.SIMULATION);
    }

    public Map<String, Object> view(SimTrain sim) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", sim.id);
        map.put("trainNumber", sim.trainNumber);
        map.put("baseTrainNumber", sim.baseTrainNumber);
        map.put("trainName", sim.trainName);
        map.put("direction", sim.direction);
        map.put("chainage", Math.round(sim.chainage));
        map.put("coordinates", corridor.pointAtChainage(sim.chainage));
        map.put("speedKmh", Math.round(sim.speedKmh * 10.0) / 10.0);
        map.put("targetSpeedKmh", sim.targetSpeedKmh);
        map.put("delayMinutes", sim.delayMinutes);
        map.put("holding", sim.holdUntil != null && Instant.now().isBefore(sim.holdUntil));
        map.put("holdUntil", sim.holdUntil);
        map.put("signalLost", sim.signalLost);
        map.put("finished", sim.finished);
        map.put("isSimulated", true);
        return map;
    }

    public Map<String, Object> status() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("mode", engine.getMode());
        map.put("running", isRunning());
        map.put("startedAt", startedAt);

        List<Map<String, Object>> trainViews = new ArrayList<>();
        for (SimTrain s : trains.values()) trainViews.add(view(s));
        map.put("trains", trainViews);

        List<Map<String, Object>> scenarioList = new ArrayList<>();
        for (Map.Entry<String, ScenarioSpec> e : SCENARIOS.entrySet()) {
            scenarioList.add(Map.of("id", e.getKey(), "label", e.getValue().label));
        }
        map.put("scenarios", scenarioList);

        List<Map<String, Object>> catalog = new ArrayList<>();
        for (TrainSchedule s : scheduleService.allBundled()) {
            catalog.add(Map.of("trainNumber", s.getTrainNumber(), "trainName", s.getTrainName(), "direction", s.getCorridorDirection()));
        }
        map.put("trainCatalog", catalog);
        map.put("maxTrains", MAX_TRAINS);
        return map;
    }
}
