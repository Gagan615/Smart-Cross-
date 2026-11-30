package com.smartcross.railradar;

import com.fasterxml.jackson.databind.JsonNode;
import com.smartcross.gis.PositionResolver;
import com.smartcross.model.Stop;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.*;

@Component
public class TrainDataNormalizer {

    public static final double MAX_SPEED_KMH = 200.0;

    public static class NormalizedLiveStatus {
        public boolean ok;
        public String trainNumber;
        public String trainName = "";
        public String startDate;
        public Instant observedAt;
        public Instant receivedAt;
        public boolean isLive = true;
        public String trackingMode;
        public String liveStatus = "";
        public boolean notStarted;
        public boolean completed;
        public boolean cancelled;
        public Double speedKmh;
        public Double delayMinutes;
        public String currentStationCode = "";
        public String currentStationName = "";
        public boolean atStation;
        public Double distanceFromOriginKm;
        public PositionResolver.GpsPoint gps;
        public List<PositionResolver.StationRouteEntry> route = new ArrayList<>();
        public List<String> issues = new ArrayList<>();
    }

    public static class NormalizedSchedule {
        public String trainNumber;
        public String trainName = "";
        public List<String> runningDays = new ArrayList<>();
        public List<Stop> stops = new ArrayList<>();
        public String source = "RAILRADAR_API";
        public boolean verified = true;
    }

    private static Double toNum(JsonNode node) {
        if (node == null || node.isNull()) return null;
        if (node.isNumber()) return node.asDouble();
        try {
            return Double.parseDouble(node.asText());
        } catch (Exception e) {
            return null;
        }
    }

    private static Instant toDate(JsonNode node) {
        if (node == null || node.isNull()) return null;
        try {
            return Instant.parse(node.asText());
        } catch (Exception e) {
            return null;
        }
    }

    private static String hhmm(JsonNode node) {
        if (node == null || node.isNull()) return null;
        String s = node.asText().trim();
        if (s.matches("^\\d{1,2}:\\d{2}.*")) {
            return s.substring(0, 5);
        }
        return null;
    }

    private static PositionResolver.GpsPoint extractGps(JsonNode loc, JsonNode root) {
        Double[][] candidates = {
            {toNum(loc != null ? loc.get("lat") : null), toNum(loc != null ? loc.get("lng") : null)},
            {toNum(loc != null ? loc.get("latitude") : null), toNum(loc != null ? loc.get("longitude") : null)},
            {toNum(root != null ? root.get("latitude") : null), toNum(root != null ? root.get("longitude") : null)},
            {toNum(root != null ? root.get("lat") : null), toNum(root != null ? root.get("lng") : null)}
        };
        for (Double[] c : candidates) {
            Double lat = c[0];
            Double lng = c[1];
            if (lat != null && lng != null && lat >= -90.0 && lat <= 90.0 && lng >= -180.0 && lng <= 180.0 && !(lat == 0.0 && lng == 0.0)) {
                return new PositionResolver.GpsPoint(lat, lng);
            }
        }
        return null;
    }

    public NormalizedLiveStatus normalizeLiveStatus(JsonNode body, String expectedTrainNumber, Instant receivedAt) {
        NormalizedLiveStatus res = new NormalizedLiveStatus();
        res.receivedAt = receivedAt != null ? receivedAt : Instant.now();

        if (body == null || !body.isObject()) {
            res.ok = false;
            res.issues.add("EMPTY_RESPONSE");
            return res;
        }
        if (body.has("success") && !body.get("success").asBoolean()) {
            res.ok = false;
            res.issues.add("API_REPORTED_FAILURE");
            return res;
        }
        JsonNode d = body.get("data");
        if (d == null || !d.isObject()) {
            res.ok = false;
            res.issues.add("MISSING_DATA");
            return res;
        }

        String trainNumber = d.has("trainNumber") ? d.get("trainNumber").asText() :
            (d.has("train") && d.get("train").has("number") ? d.get("train").get("number").asText() : "");
        if (expectedTrainNumber != null && !trainNumber.isEmpty() && !trainNumber.equals(expectedTrainNumber)) {
            res.ok = false;
            res.issues.add("TRAIN_NUMBER_MISMATCH:" + trainNumber);
            return res;
        }

        JsonNode loc = d.get("currentLocation");
        Instant observedAt = toDate(d.get("lastUpdatedAt"));
        if (observedAt == null && body.has("meta")) {
            observedAt = toDate(body.get("meta").get("timestamp"));
        }
        if (observedAt == null) {
            observedAt = res.receivedAt;
            res.issues.add("NO_TIMESTAMP_USING_RECEIVED_AT");
        }
        if (observedAt.isAfter(res.receivedAt.plusMillis(300000L))) {
            res.issues.add("TIMESTAMP_IN_FUTURE");
            observedAt = res.receivedAt;
        }

        Double speedKmh = toNum(loc != null ? loc.get("speedKmh") : null);
        if (speedKmh != null && (speedKmh < 0.0 || speedKmh > MAX_SPEED_KMH)) {
            res.issues.add("SPEED_OUT_OF_RANGE");
            speedKmh = null;
        }

        Double delayMinutes = toNum(d.get("delayMinutes"));
        if (delayMinutes == null && loc != null) delayMinutes = toNum(loc.get("delayMinutes"));
        if (delayMinutes != null && Math.abs(delayMinutes) > 24 * 60) {
            res.issues.add("DELAY_OUT_OF_RANGE");
            delayMinutes = null;
        }

        Double distanceFromOriginKm = toNum(loc != null ? loc.get("distanceFromOriginKm") : null);
        if (distanceFromOriginKm != null && distanceFromOriginKm < 0.0) {
            res.issues.add("NEGATIVE_DISTANCE");
            distanceFromOriginKm = null;
        }

        List<PositionResolver.StationRouteEntry> route = new ArrayList<>();
        if (d.has("route") && d.get("route").isArray()) {
            for (JsonNode r : d.get("route")) {
                String code = r.has("stationCode") ? r.get("stationCode").asText() :
                    (r.has("station") && r.get("station").has("code") ? r.get("station").get("code").asText() : "");
                Double dist = toNum(r.get("distance"));
                if (!code.isEmpty()) {
                    route.add(new PositionResolver.StationRouteEntry(code.toUpperCase(), dist));
                }
            }
        }

        String liveStatus = d.has("status") ? d.get("status").asText().toLowerCase() : "";
        PositionResolver.GpsPoint gps = extractGps(loc, d);
        boolean hasPosition = gps != null || distanceFromOriginKm != null;
        if (!hasPosition) res.issues.add("NO_POSITION");

        res.ok = true;
        res.trainNumber = !trainNumber.isEmpty() ? trainNumber : expectedTrainNumber;
        res.trainName = d.has("trainName") ? d.get("trainName").asText() : (d.has("train") && d.get("train").has("name") ? d.get("train").get("name").asText() : "");
        res.startDate = d.has("startDate") ? d.get("startDate").asText() : null;
        res.observedAt = observedAt;
        res.isLive = !d.has("isLive") || d.get("isLive").asBoolean();
        res.trackingMode = d.has("trackingMode") ? d.get("trackingMode").asText() : null;
        res.liveStatus = liveStatus;
        res.notStarted = Set.of("not-started", "not_started", "scheduled", "yet-to-start").contains(liveStatus);
        res.completed = Set.of("completed", "reached", "arrived-destination", "terminated").contains(liveStatus);
        res.cancelled = "cancelled".equals(liveStatus);
        res.speedKmh = speedKmh;
        res.delayMinutes = delayMinutes;
        res.currentStationCode = loc != null && loc.has("stationCode") ? loc.get("stationCode").asText().toUpperCase() : "";
        res.currentStationName = loc != null && loc.has("stationName") ? loc.get("stationName").asText() : "";
        res.atStation = loc != null && loc.has("status") && "at-station".equals(loc.get("status").asText());
        res.distanceFromOriginKm = distanceFromOriginKm;
        res.gps = gps;
        res.route = route;
        return res;
    }

    public NormalizedSchedule normalizeSchedule(JsonNode body, String expectedTrainNumber) {
        if (body == null || !body.has("data")) return null;
        JsonNode d = body.get("data");
        if (d == null || !d.has("route") || !d.get("route").isArray() || d.get("route").isEmpty()) return null;

        JsonNode train = d.get("train");
        List<Stop> stops = new ArrayList<>();
        for (JsonNode r : d.get("route")) {
            String code = r.has("station") && r.get("station").has("code") ? r.get("station").get("code").asText() :
                (r.has("stationCode") ? r.get("stationCode").asText() : "");
            if (code.isEmpty()) continue;
            String name = r.has("station") && r.get("station").has("name") ? r.get("station").get("name").asText() :
                (r.has("stationName") ? r.get("stationName").asText() : "");
            String arr = hhmm(r.get("arrival"));
            String dep = hhmm(r.get("departure"));
            Double depDay = toNum(r.get("departureDay"));
            if (depDay == null) depDay = toNum(r.get("arrivalDay"));
            int dayOffset = Math.max(0, (depDay != null ? depDay.intValue() : 1) - 1);
            Double dist = toNum(r.get("distance"));
            boolean isHalt = !r.has("isHalt") || r.get("isHalt").asBoolean();

            Stop s = new Stop(code.toUpperCase(), name, arr, dep, dayOffset, dist, isHalt);
            if (r.has("station")) {
                s.setLat(toNum(r.get("station").get("lat")));
                s.setLng(toNum(r.get("station").get("lng")));
            }
            stops.add(s);
        }

        List<String> runDays = new ArrayList<>();
        if (train != null && train.has("runDays") && train.get("runDays").isArray()) {
            for (JsonNode x : train.get("runDays")) {
                String day = x.asText().trim();
                if (day.length() >= 3) runDays.add(day.substring(0, 3).toUpperCase());
            }
        }

        NormalizedSchedule ns = new NormalizedSchedule();
        ns.trainNumber = train != null && train.has("number") ? train.get("number").asText() : expectedTrainNumber;
        ns.trainName = train != null && train.has("name") ? train.get("name").asText() : "";
        ns.runningDays = runDays;
        ns.stops = stops;
        return ns;
    }
}
