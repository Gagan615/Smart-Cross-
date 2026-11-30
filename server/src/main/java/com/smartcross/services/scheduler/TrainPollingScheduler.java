package com.smartcross.services.scheduler;

import com.smartcross.config.Constants;
import com.smartcross.config.CorridorConfig;
import com.smartcross.engine.CorridorEngine;
import com.smartcross.model.Train;
import com.smartcross.prediction.FallbackPredictor;
import com.smartcross.prediction.HistoricalService;
import com.smartcross.railradar.*;
import com.smartcross.repository.InMemoryStore;
import com.smartcross.services.alert.AlertService;
import com.smartcross.settings.SettingsService;
import com.smartcross.settings.Thresholds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class TrainPollingScheduler {
    private static final Logger log = LoggerFactory.getLogger(TrainPollingScheduler.class);

    @Value("${smartcross.poll.pre-minutes:60}")
    private int prePollMinutes;

    @Value("${smartcross.poll.post-clear-minutes:15}")
    private int postClearMinutes;

    @Value("${smartcross.poll.interval.far-seconds:180}")
    private int pollIntervalFarSeconds;

    @Value("${smartcross.poll.interval.mid-seconds:60}")
    private int pollIntervalMidSeconds;

    @Value("${smartcross.poll.interval.near-seconds:20}")
    private int pollIntervalNearSeconds;

    private final CorridorEngine engine;
    private final AlertService alertService;
    private final LiveTrainService liveTrainService;
    private final TrainScheduleService trainScheduleService;
    private final RailRadarClient railRadarClient;
    private final HistoricalService historicalService;
    private final SettingsService settingsService;
    private final InMemoryStore inMemoryStore;

    private final Map<String, TrainPlan> plans = new ConcurrentHashMap<>();
    private volatile boolean running = true;
    private volatile boolean busy = false;
    private volatile Instant lastTickAt = null;

    public TrainPollingScheduler(@Lazy CorridorEngine engine,
                                 AlertService alertService,
                                 LiveTrainService liveTrainService,
                                 TrainScheduleService trainScheduleService,
                                 RailRadarClient railRadarClient,
                                 HistoricalService historicalService,
                                 SettingsService settingsService,
                                 InMemoryStore inMemoryStore) {
        this.engine = engine;
        this.alertService = alertService;
        this.liveTrainService = liveTrainService;
        this.trainScheduleService = trainScheduleService;
        this.railRadarClient = railRadarClient;
        this.historicalService = historicalService;
        this.settingsService = settingsService;
        this.inMemoryStore = inMemoryStore;
    }

    public static class TrainPlan {
        public String trainNumber;
        public String trainName;
        public String direction;
        public String scheduleSource;
        public Boolean scheduleVerified;
        public Instant scheduledEntry;
        public Instant scheduledExit;
        public Instant expectedEntry;
        public Instant expectedExit;
        public Instant pollStart;
        public Instant pollEnd;
        public Integer intervalSeconds;
        public Instant lastPolledAt;
        public Instant nextPollAt;
        public String lastResult;
        public Instant lastObservedAt;
        public String lastIngest;
        public int consecutiveErrors = 0;
        public String error;
        public Double priorityEta;
    }

    public void start() {
        this.running = true;
        try { tick(); } catch (Exception ignored) {}
    }

    public void stop() {
        this.running = false;
    }

    public void refreshPlans(Instant now) {
        Thresholds t = settingsService.getThresholds();
        List<String> monitored = settingsService.getMonitoredTrains();
        int scheduled = 0;

        for (String n : monitored) {
            var schedule = trainScheduleService.getSchedule(n);
            if (schedule == null) {
                TrainPlan p = new TrainPlan();
                p.trainNumber = n;
                p.error = "NO_SCHEDULE";
                plans.put(n, p);
                continue;
            }
            var timing = trainScheduleService.nearestCorridorTiming(schedule, now);
            if (timing == null) {
                TrainPlan p = new TrainPlan();
                p.trainNumber = n;
                p.error = "NO_CORRIDOR_TIMING";
                plans.put(n, p);
                continue;
            }
            scheduled++;

            var engineTrain = engine.getTrains().get(n);
            var knownDelay = engineTrain != null ? engineTrain.knownDelay : null;
            double delayMin = 0;
            if (knownDelay != null && (now.toEpochMilli() - knownDelay.observedAt.toEpochMilli()) / 60000.0 <= t.RECENT_DELAY_VALIDITY_MINUTES) {
                delayMin = knownDelay.minutes;
            }
            long delayMs = (long) Math.max(0, delayMin * 60000.0);
            Instant expectedEntry = timing.entryTime.plusMillis(delayMs);
            Instant expectedExit = timing.exitTime.plusMillis(delayMs);
            Instant pollStart = expectedEntry.minusSeconds((long) prePollMinutes * 60L);
            Instant pollEnd = expectedExit.plusSeconds((long) postClearMinutes * 60L);
            Instant trackStart = expectedEntry.minusSeconds((long) t.PREDICTION_LOOKAHEAD_MINUTES * 60L);

            TrainPlan prev = plans.get(n);
            TrainPlan plan = prev != null ? prev : new TrainPlan();
            plan.trainNumber = n;
            plan.trainName = schedule.trainName;
            plan.direction = timing.direction;
            plan.scheduleSource = schedule.source;
            plan.scheduleVerified = schedule.verified;
            plan.scheduledEntry = timing.entryTime;
            plan.scheduledExit = timing.exitTime;
            plan.expectedEntry = expectedEntry;
            plan.expectedExit = expectedExit;
            plan.pollStart = pollStart;
            plan.pollEnd = pollEnd;
            plan.error = null;
            plans.put(n, plan);

            boolean shouldTrack = !now.isBefore(trackStart) && !now.isAfter(pollEnd);
            var live = engineTrain != null ? engineTrain.lastObservation : null;
            boolean liveNearCorridor = live != null && live.chainage != null &&
                    live.chainage > -5000 && live.chainage < CorridorConfig.STATIONS.get("DBN").chainage + 5000 &&
                    (now.toEpochMilli() - live.observedAt.toEpochMilli()) / 1000.0 < t.MAX_DEAD_RECKONING_SECONDS;

            if (shouldTrack || liveNearCorridor) {
                var hist = historicalService.getTrainHistory(n);
                var reg = engine.upsertTrain(n);
                reg.trainName = schedule.trainName;
                reg.direction = timing.direction;
                reg.timing = timing;
                reg.historical = hist.perCrossing;
                reg.historicalSpeedKmh = hist.avgSpeedKmh;
                reg.meta = Map.of("scheduleSource", schedule.source != null ? schedule.source : "", "scheduleVerified", schedule.verified != null && schedule.verified);
            } else if (engineTrain != null && engineTrain.finishedAt == null) {
                engine.removeTrain(n);
            }
        }
        engine.coverage = Map.of("scheduledTrains", scheduled, "monitoredTrains", monitored.size());
    }

    public Integer intervalFor(TrainPlan plan, Instant now) {
        if (plan == null || plan.error != null) return null;
        var r = engine.getLastTrainResults().get(plan.trainNumber);
        var engineTrain = engine.getTrains().get(plan.trainNumber);
        boolean inWindow = !now.isBefore(plan.pollStart) && !now.isAfter(plan.pollEnd);
        boolean live = engineTrain != null && engineTrain.lastObservation != null && engineTrain.lastObservation.chainage != null;
        if (!inWindow && !(live && engineTrain != null && engineTrain.finishedAt == null)) return null;
        if ("NOT_STARTED".equals(plan.lastResult) || "CANCELLED".equals(plan.lastResult)) return 300;
        if ("COMPLETED".equals(plan.lastResult)) return null;

        Double eta = null;
        if (r != null) {
            var next = r.predictions.stream()
                    .filter(p -> "APPROACHING".equals(p.status) && p.etaSeconds != null)
                    .min(Comparator.comparingDouble(p -> p.etaSeconds));
            if (next.isPresent()) {
                eta = next.get().etaSeconds;
            }
            if (r.predictions.stream().allMatch(p -> "PASSED".equals(p.status)) && r.level <= 2) {
                return null;
            }
        }

        int interval;
        if (eta == null || (r != null && r.level > 2)) {
            interval = pollIntervalFarSeconds;
        } else if (eta <= 5 * 60) {
            interval = pollIntervalNearSeconds;
        } else if (eta <= 15 * 60) {
            interval = pollIntervalMidSeconds;
        } else {
            interval = pollIntervalFarSeconds;
        }

        var st = railRadarClient.status();
        if (st.dailyBudget > 0 && st.callsToday >= st.dailyBudget * 0.8) {
            interval *= 3;
        }
        plan.priorityEta = eta;
        return interval;
    }

    @Scheduled(fixedDelayString = "${smartcross.scheduler.tick-seconds:15}000")
    public void tick() {
        if (!running || busy) return;
        if (!Constants.Mode.LIVE.equals(engine.getMode())) return;
        busy = true;
        try {
            Instant now = Instant.now();
            this.lastTickAt = now;
            refreshPlans(now);
            if (!railRadarClient.isConfigured()) return;

            List<TrainPlan> due = new ArrayList<>();
            for (TrainPlan plan : plans.values()) {
                Integer interval = intervalFor(plan, now);
                plan.intervalSeconds = interval;
                if (interval == null) {
                    plan.nextPollAt = null;
                    continue;
                }
                long last = plan.lastPolledAt != null ? plan.lastPolledAt.toEpochMilli() : 0L;
                plan.nextPollAt = Instant.ofEpochMilli(Math.max(now.toEpochMilli(), last + interval * 1000L));
                if (now.toEpochMilli() - last >= interval * 1000L) {
                    due.add(plan);
                }
            }

            due.sort(Comparator.comparingDouble(p -> (p.priorityEta != null ? p.priorityEta : 1e9)));

            var st = railRadarClient.status();
            boolean overBudget = st.dailyBudget >= 0 && st.callsToday >= st.dailyBudget;
            for (TrainPlan plan : due) {
                if (overBudget && !(plan.priorityEta != null && plan.priorityEta <= 10 * 60)) {
                    plan.lastResult = "SKIPPED_BUDGET";
                    continue;
                }
                var gate = railRadarClient.canCallNow();
                if (!gate.ok) {
                    plan.lastResult = "SKIPPED_" + gate.reason;
                    if ("QUOTA_EXHAUSTED".equals(gate.reason) || "AUTH_FAILED".equals(gate.reason)) {
                        warn(gate.reason);
                    }
                    break;
                }
                pollTrain(plan);
            }
            if (overBudget) {
                warn("DAILY_BUDGET_SPENT");
            }
        } catch (Exception e) {
            log.error("tick failed: {}", e.getMessage(), e);
        } finally {
            busy = false;
        }
    }

    public void pollTrain(TrainPlan plan) {
        var engineTrain = engine.getTrains().get(plan.trainNumber);
        var timing = engineTrain != null ? engineTrain.timing : null;
        plan.lastPolledAt = Instant.now();

        com.smartcross.gis.PositionResolver.KmPosts kmPosts = timing != null ? new com.smartcross.gis.PositionResolver.KmPosts(timing.ptaKm, timing.dbnKm) : null;
        LiveTrainService.LiveTrainResult res = liveTrainService.fetchLiveTrain(plan.trainNumber, kmPosts, "LIVE_POLL", true);
        if (!Constants.Mode.LIVE.equals(engine.getMode())) return;

        if (!res.ok) {
            plan.lastResult = res.errorCode != null ? res.errorCode : "ERROR";
            plan.consecutiveErrors++;
            if ("UNAUTHORIZED".equals(res.errorCode) || (res.status != null && res.status == 401)) {
                warn("AUTH_FAILED");
            }
            return;
        }

        plan.consecutiveErrors = 0;
        var o = res.observation;
        if (o == null) {
            plan.lastResult = "NO_POSITION";
            return;
        }
        var norm = res.normalized;
        if (norm != null && norm.cancelled) plan.lastResult = "CANCELLED";
        else if (norm != null && norm.notStarted) plan.lastResult = "NOT_STARTED";
        else if (norm != null && norm.completed) plan.lastResult = "COMPLETED";
        else if (o.chainage == null) plan.lastResult = "NO_POSITION";
        else plan.lastResult = "OK";

        plan.lastObservedAt = o.observedAt;

        var reg = engine.upsertTrain(plan.trainNumber);
        if (norm != null && norm.trainName != null) reg.trainName = norm.trainName;
        else if (plan.trainName != null) reg.trainName = plan.trainName;
        reg.direction = plan.direction;
        reg.timing = timing;

        var accepted = engine.ingestObservation(plan.trainNumber, o, Constants.Mode.LIVE);
        plan.lastIngest = accepted.reason != null ? accepted.reason : "ACCEPTED";
    }

    public void warn(String code) {
        if (alertService == null) return;
        String title;
        String message;
        switch (code) {
            case "QUOTA_EXHAUSTED":
                title = "RailRadar quota exhausted";
                message = "Live polling paused; predictions fall back to timetable and historical estimates.";
                break;
            case "AUTH_FAILED":
                title = "RailRadar authentication failed";
                message = "Check RAILRADAR_API_KEY. Predictions fall back to timetable estimates.";
                break;
            case "DAILY_BUDGET_SPENT":
                title = "Daily API budget reached";
                message = "Only trains about to reach a crossing are polled until tomorrow to preserve the monthly quota.";
                break;
            default:
                title = code;
                message = code;
                break;
        }
        alertService.systemWarning(Constants.Mode.LIVE, code, title, message, Constants.AlertSeverity.WARNING, 1800);
    }

    public TrainPlan refreshNow(String trainNumber) {
        Instant now = Instant.now();
        refreshPlans(now);
        TrainPlan plan = plans.computeIfAbsent(trainNumber, k -> {
            TrainPlan p = new TrainPlan();
            p.trainNumber = k;
            return p;
        });

        if (!engine.getTrains().containsKey(plan.trainNumber)) {
            var schedule = trainScheduleService.getSchedule(plan.trainNumber);
            var timing = schedule != null ? trainScheduleService.nearestCorridorTiming(schedule, now) : null;
            var reg = engine.upsertTrain(plan.trainNumber);
            reg.trainName = schedule != null ? schedule.trainName : "";
            reg.direction = timing != null ? timing.direction : "UNKNOWN";
            reg.timing = timing;
            plan.direction = reg.direction;
        }

        pollTrain(plan);
        plans.put(plan.trainNumber, plan);

        Train trainDoc = inMemoryStore.findTrainByNumber(plan.trainNumber);
        if (trainDoc != null) {
            trainDoc.lastPolledAt = Instant.now();
            inMemoryStore.saveTrain(trainDoc);
        }
        return plan;
    }

    public Map<String, Object> status() {
        List<Map<String, Object>> planList = plans.values().stream()
                .map(p -> {
                    Map<String, Object> m = new HashMap<>();
                    m.put("trainNumber", p.trainNumber);
                    m.put("trainName", p.trainName);
                    m.put("direction", p.direction);
                    m.put("scheduleSource", p.scheduleSource);
                    m.put("scheduleVerified", p.scheduleVerified);
                    m.put("scheduledEntry", p.scheduledEntry);
                    m.put("expectedEntry", p.expectedEntry);
                    m.put("pollStart", p.pollStart);
                    m.put("pollEnd", p.pollEnd);
                    m.put("intervalSeconds", p.intervalSeconds);
                    m.put("lastPolledAt", p.lastPolledAt);
                    m.put("nextPollAt", p.nextPollAt);
                    m.put("lastResult", p.lastResult);
                    m.put("error", p.error);
                    return m;
                })
                .sorted((a, b) -> {
                    Instant ea = (Instant) a.get("expectedEntry");
                    Instant eb = (Instant) b.get("expectedEntry");
                    if (ea == null && eb == null) return 0;
                    if (ea == null) return 1;
                    if (eb == null) return -1;
                    return ea.compareTo(eb);
                })
                .toList();

        Map<String, Object> res = new HashMap<>();
        res.put("running", running && Constants.Mode.LIVE.equals(engine.getMode()));
        res.put("lastTickAt", lastTickAt);
        res.put("plans", planList);
        return res;
    }
}
