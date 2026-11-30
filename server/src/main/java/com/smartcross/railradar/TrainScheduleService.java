package com.smartcross.railradar;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartcross.config.Constants;
import com.smartcross.config.CorridorConfig;
import com.smartcross.model.Stop;
import com.smartcross.model.TrainSchedule;
import com.smartcross.prediction.FallbackPredictor;
import com.smartcross.repository.InMemoryStore;
import com.smartcross.util.TimeUtil;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import java.io.InputStream;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class TrainScheduleService {

    private final InMemoryStore store;
    private final RailRadarClient client;
    private final TrainDataNormalizer normalizer;
    private final CorridorConfig corridor;

    @Value("${smartcross.railradar.fetch-schedules-from-api:false}")
    private boolean fetchSchedulesFromApi;

    @Value("${smartcross.railradar.schedule-refresh-days:30}")
    private int scheduleRefreshDays;

    private final Map<String, TrainSchedule> bundled = new LinkedHashMap<>();
    private final Map<String, TrainSchedule> memo = new ConcurrentHashMap<>();

    public TrainScheduleService(InMemoryStore store, RailRadarClient client, TrainDataNormalizer normalizer, CorridorConfig corridor) {
        this.store = store;
        this.client = client;
        this.normalizer = normalizer;
        this.corridor = corridor;
    }

    @PostConstruct
    public void init() {
        loadBundledTimetable();
    }

    private void loadBundledTimetable() {
        try {
            ObjectMapper mapper = new ObjectMapper();
            InputStream is = new ClassPathResource("data/bundledTimetable.json").getInputStream();
            JsonNode root = mapper.readTree(is);
            if (root.has("trains") && root.get("trains").isArray()) {
                for (JsonNode t : root.get("trains")) {
                    TrainSchedule ts = new TrainSchedule();
                    ts.setTrainNumber(t.get("trainNumber").asText());
                    ts.setTrainName(t.has("trainName") ? t.get("trainName").asText() : "");
                    ts.setCorridorDirection(t.has("corridorDirection") ? t.get("corridorDirection").asText() : "UNKNOWN");
                    ts.setSource("BUNDLED_SEED");
                    ts.setVerified(false);

                    List<String> days = new ArrayList<>();
                    if (t.has("runningDays")) {
                        for (JsonNode d : t.get("runningDays")) days.add(d.asText());
                    }
                    ts.setRunningDays(days);

                    List<Stop> stops = new ArrayList<>();
                    if (t.has("stops")) {
                        for (JsonNode s : t.get("stops")) {
                            Stop stop = new Stop(
                                s.get("stationCode").asText(),
                                s.has("stationName") ? s.get("stationName").asText() : "",
                                s.has("arrivalTime") && !s.get("arrivalTime").isNull() ? s.get("arrivalTime").asText() : null,
                                s.has("departureTime") && !s.get("departureTime").isNull() ? s.get("departureTime").asText() : null,
                                s.has("dayOffset") ? s.get("dayOffset").asInt() : 0,
                                s.has("distanceKm") && !s.get("distanceKm").isNull() ? s.get("distanceKm").asDouble() : null,
                                !s.has("isHalt") || s.get("isHalt").asBoolean()
                            );
                            stops.add(stop);
                        }
                    }
                    ts.setStops(stops);
                    bundled.put(ts.getTrainNumber(), ts);
                    store.saveTrainSchedule(ts);
                }
            }
        } catch (Exception e) {
            throw new RuntimeException("Failed to load bundledTimetable.json", e);
        }
    }

    public List<TrainSchedule> allBundled() {
        return new ArrayList<>(bundled.values());
    }

    public TrainSchedule bundledSchedule(String trainNumber) {
        return bundled.get(trainNumber);
    }

    public static String inferDirection(List<Stop> stops) {
        int p = -1;
        int d = -1;
        for (int i = 0; i < stops.size(); i++) {
            if ("PTA".equalsIgnoreCase(stops.get(i).getStationCode())) p = i;
            if ("DBN".equalsIgnoreCase(stops.get(i).getStationCode())) d = i;
        }
        if (p == -1 || d == -1) return Constants.Direction.UNKNOWN;
        return p < d ? Constants.Direction.PATIALA_TO_DHABLAN : Constants.Direction.DHABLAN_TO_PATIALA;
    }

    public TrainSchedule getSchedule(String trainNumber) {
        String key = String.valueOf(trainNumber);
        if (memo.containsKey(key)) return memo.get(key);

        TrainSchedule schedule = store.findTrainScheduleByNumber(key);
        boolean stale = schedule == null ||
            (System.currentTimeMillis() - schedule.getFetchedAt().toEpochMilli()) > scheduleRefreshDays * 86400000L;

        if (fetchSchedulesFromApi && client.isConfigured() && (stale || !"RAILRADAR_API".equals(schedule.getSource()))) {
            RailRadarClient.ApiResponse res = client.get("/v1/trains/" + key, 3600000L, key, "SCHEDULE");
            if (res.ok) {
                TrainDataNormalizer.NormalizedSchedule norm = normalizer.normalizeSchedule(res.data, key);
                if (norm != null && !norm.stops.isEmpty()) {
                    TrainSchedule ts = new TrainSchedule();
                    ts.setTrainNumber(norm.trainNumber);
                    ts.setTrainName(norm.trainName);
                    ts.setRunningDays(norm.runningDays);
                    ts.setStops(norm.stops);
                    ts.setCorridorDirection(inferDirection(norm.stops));
                    ts.setSource("RAILRADAR_API");
                    ts.setVerified(true);
                    ts.setFetchedAt(Instant.now());
                    store.saveTrainSchedule(ts);
                    schedule = ts;
                }
            }
        }

        if (schedule == null) schedule = bundledSchedule(key);
        if (schedule != null && ("UNKNOWN".equals(schedule.getCorridorDirection()) || schedule.getCorridorDirection() == null)) {
            schedule.setCorridorDirection(inferDirection(schedule.getStops()));
        }

        if (schedule != null) memo.put(key, schedule);
        return schedule;
    }

    public FallbackPredictor.CorridorTiming corridorTiming(TrainSchedule schedule, String journeyStartDate) {
        if (schedule == null || schedule.getStops() == null) return null;
        Stop pta = schedule.getStops().stream().filter(s -> "PTA".equalsIgnoreCase(s.getStationCode())).findFirst().orElse(null);
        Stop dbn = schedule.getStops().stream().filter(s -> "DBN".equalsIgnoreCase(s.getStationCode())).findFirst().orElse(null);
        if (pta == null || dbn == null) return null;

        String direction = schedule.getCorridorDirection() != null && !Constants.Direction.UNKNOWN.equals(schedule.getCorridorDirection())
            ? schedule.getCorridorDirection() : inferDirection(schedule.getStops());

        Instant ptaArrival = pta.getArrivalTime() != null ? TimeUtil.istTimeOnDate(journeyStartDate, pta.getArrivalTime(), pta.getDayOffset()) : null;
        Instant ptaDeparture = pta.getDepartureTime() != null ? TimeUtil.istTimeOnDate(journeyStartDate, pta.getDepartureTime(), pta.getDayOffset()) : null;
        Instant dbnArrival = dbn.getArrivalTime() != null ? TimeUtil.istTimeOnDate(journeyStartDate, dbn.getArrivalTime(), dbn.getDayOffset()) : null;
        Instant dbnDeparture = dbn.getDepartureTime() != null ? TimeUtil.istTimeOnDate(journeyStartDate, dbn.getDepartureTime(), dbn.getDayOffset()) : null;

        boolean isPtaToDbn = Constants.Direction.PATIALA_TO_DHABLAN.equals(direction);
        Instant entryTime = isPtaToDbn
            ? (ptaDeparture != null ? ptaDeparture : ptaArrival)
            : (dbnDeparture != null ? dbnDeparture : dbnArrival);
        Instant exitTime = isPtaToDbn
            ? (dbnArrival != null ? dbnArrival : dbnDeparture)
            : (ptaArrival != null ? ptaArrival : ptaDeparture);

        if (entryTime == null || exitTime == null) return null;
        if (exitTime.isBefore(entryTime)) exitTime = exitTime.plusMillis(86400000L);
        if (exitTime.toEpochMilli() - entryTime.toEpochMilli() > 3 * 3600000L) return null;

        List<String> runningDays = schedule.getRunningDays();
        boolean runsOnDate = runningDays == null || runningDays.isEmpty() ||
            runningDays.contains(TimeUtil.istDayName(TimeUtil.istTimeOnDate(journeyStartDate, "12:00", 0)));

        FallbackPredictor.CorridorTiming ct = new FallbackPredictor.CorridorTiming();
        ct.direction = direction;
        ct.journeyStartDate = journeyStartDate;
        ct.entryCode = isPtaToDbn ? "PTA" : "DBN";
        ct.exitCode = isPtaToDbn ? "DBN" : "PTA";
        ct.entryTime = entryTime;
        ct.exitTime = exitTime;
        ct.ptaKm = pta.getDistanceKm();
        ct.dbnKm = dbn.getDistanceKm();
        ct.ptaArrival = ptaArrival;
        ct.ptaDeparture = ptaDeparture;
        ct.dbnArrival = dbnArrival;
        ct.dbnDeparture = dbnDeparture;
        ct.runsOnDate = runsOnDate;
        return ct;
    }

    public FallbackPredictor.CorridorTiming nearestCorridorTiming(TrainSchedule schedule, Instant now) {
        if (schedule == null) return null;
        String today = TimeUtil.istDateString(now);
        int maxOffset = schedule.getStops().stream().mapToInt(Stop::getDayOffset).max().orElse(0);

        List<FallbackPredictor.CorridorTiming> candidates = new ArrayList<>();
        for (int back = -1; back <= maxOffset + 1; back++) {
            FallbackPredictor.CorridorTiming ct = corridorTiming(schedule, TimeUtil.addDays(today, -back));
            if (ct != null && ct.runsOnDate) candidates.add(ct);
        }
        if (candidates.isEmpty()) return null;

        candidates.sort(Comparator.comparingLong(ct -> {
            if (now.isBefore(ct.entryTime)) return ct.entryTime.toEpochMilli() - now.toEpochMilli();
            if (now.isAfter(ct.exitTime)) return now.toEpochMilli() - ct.exitTime.toEpochMilli();
            return 0L;
        }));
        return candidates.get(0);
    }
}
