package com.smartcross.railradar;

import com.smartcross.config.Constants;
import com.smartcross.config.CorridorConfig;
import com.smartcross.gis.PositionResolver;
import com.smartcross.simulation.SimulationEngine;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.*;

@Component
public class MockRailRadarProvider {

    private final CorridorConfig corridor;
    public static final double ORIGIN_OFFSET_KM = 20.0;

    public MockRailRadarProvider(CorridorConfig corridor) {
        this.corridor = corridor;
    }

    public PositionResolver.KmPosts kmPosts(String direction) {
        double lenKm = corridor.CORRIDOR_LENGTH_M / 1000.0;
        return Constants.Direction.DHABLAN_TO_PATIALA.equals(direction)
            ? new PositionResolver.KmPosts(ORIGIN_OFFSET_KM + lenKm, ORIGIN_OFFSET_KM)
            : new PositionResolver.KmPosts(ORIGIN_OFFSET_KM, ORIGIN_OFFSET_KM + lenKm);
    }

    public double chainageToKm(double chainage, String direction) {
        PositionResolver.KmPosts posts = kmPosts(direction);
        return posts.ptaKm + (chainage / corridor.CORRIDOR_LENGTH_M) * (posts.dbnKm - posts.ptaKm);
    }

    public Map<String, Object> buildLivePayload(SimulationEngine.SimTrain sim, Instant now) {
        PositionResolver.KmPosts posts = kmPosts(sim.direction);
        boolean atPta = Math.abs(sim.chainage - corridor.STATIONS.get("PTA").chainage) < 150.0 && sim.speedKmh < 1.0;
        boolean atDbn = Math.abs(sim.chainage - corridor.STATIONS.get("DBN").chainage) < 150.0 && sim.speedKmh < 1.0;

        List<Map<String, Object>> route = new ArrayList<>();
        route.add(Map.of("sequence", 1, "stationCode", "SIMO", "stationName", "Simulation origin", "isHalt", true, "distance", 0.0));
        route.add(Map.of("sequence", 2, "stationCode", "PTA", "stationName", "Patiala", "isHalt", true, "distance", Math.round(posts.ptaKm * 1000.0) / 1000.0));
        route.add(Map.of("sequence", 3, "stationCode", "DBN", "stationName", "Dhablan", "isHalt", true, "distance", Math.round(posts.dbnKm * 1000.0) / 1000.0));

        if (Constants.Direction.DHABLAN_TO_PATIALA.equals(sim.direction)) {
            Map<String, Object> pta = route.get(1);
            Map<String, Object> dbn = route.get(2);
            route.set(1, dbn);
            route.set(2, pta);
        }

        Instant observedAt = (sim.signalLost && sim.lastSignalAt != null) ? sim.lastSignalAt : now;
        double displayChainage = sim.signalLost ? sim.lastSignalChainage : sim.chainage;
        double displaySpeed = sim.signalLost ? sim.lastSignalSpeed : sim.speedKmh;

        Map<String, Object> loc = new LinkedHashMap<>();
        loc.put("stationCode", atPta ? "PTA" : atDbn ? "DBN" : "");
        loc.put("stationName", atPta ? "Patiala" : atDbn ? "Dhablan" : "");
        loc.put("status", atPta || atDbn ? "at-station" : "running");
        loc.put("isHalt", atPta || atDbn);
        loc.put("distanceFromOriginKm", Math.round(chainageToKm(displayChainage, sim.direction) * 1000.0) / 1000.0);
        loc.put("speedKmh", Math.round(displaySpeed * 10.0) / 10.0);
        loc.put("delayMinutes", sim.delayMinutes);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("trainNumber", sim.trainNumber);
        data.put("trainName", sim.trainName);
        data.put("startDate", now.toString().substring(0, 10));
        data.put("lastUpdatedAt", observedAt.toString());
        data.put("status", sim.finished ? "completed" : "running");
        data.put("isLive", true);
        data.put("trackingMode", "simulation");
        data.put("delayMinutes", sim.delayMinutes);
        data.put("currentLocation", loc);
        data.put("route", route);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", true);
        res.put("data", data);
        res.put("meta", Map.of("source", "simulation", "timestamp", now.toString()));
        return res;
    }
}
