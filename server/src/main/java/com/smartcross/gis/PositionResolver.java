package com.smartcross.gis;

import com.smartcross.config.CorridorConfig;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
public class PositionResolver {

    public static final double GPS_TOLERANCE_M = 300.0;
    public static final double MIN_CORRIDOR_KM = 8.0;
    public static final double MAX_CORRIDOR_KM = 20.0;

    private final CorridorConfig corridor;

    public PositionResolver(CorridorConfig corridor) {
        this.corridor = corridor;
    }

    public static class KmPosts {
        public Double ptaKm;
        public Double dbnKm;

        public KmPosts() {}

        public KmPosts(Double ptaKm, Double dbnKm) {
            this.ptaKm = ptaKm;
            this.dbnKm = dbnKm;
        }
    }

    public static class ChainageResolution {
        public Double chainage;
        public String method;
        public Double offTrackMeters;
        public List<String> issues = new ArrayList<>();

        public ChainageResolution(Double chainage, String method, Double offTrackMeters, List<String> issues) {
            this.chainage = chainage;
            this.method = method;
            this.offTrackMeters = offTrackMeters;
            this.issues = issues;
        }
    }

    public static class StationRouteEntry {
        public String stationCode;
        public Double distanceKm;

        public StationRouteEntry(String stationCode, Double distanceKm) {
            this.stationCode = stationCode;
            this.distanceKm = distanceKm;
        }
    }

    public static class GpsPoint {
        public double lat;
        public double lng;

        public GpsPoint(double lat, double lng) {
            this.lat = lat;
            this.lng = lng;
        }
    }

    public static class ObservationInput {
        public GpsPoint gps;
        public List<StationRouteEntry> route = new ArrayList<>();
        public Double distanceFromOriginKm;
        public boolean atStation;
        public String currentStationCode;
    }

    public ChainageResolution resolveChainage(ObservationInput obs, KmPosts kmPosts) {
        List<String> issues = new ArrayList<>();

        if (obs.gps != null) {
            CorridorConfig.ChainageResult c = corridor.chainageOf(new double[]{obs.gps.lng, obs.gps.lat});
            if (c.offTrackMeters <= GPS_TOLERANCE_M) {
                return new ChainageResolution(c.chainage, "GPS", c.offTrackMeters, issues);
            }
            issues.add("GPS_OFF_TRACK_" + Math.round(c.offTrackMeters) + "M");
        }

        StationRouteEntry routePta = null;
        StationRouteEntry routeDbn = null;
        if (obs.route != null) {
            for (StationRouteEntry r : obs.route) {
                if ("PTA".equalsIgnoreCase(r.stationCode)) routePta = r;
                if ("DBN".equalsIgnoreCase(r.stationCode)) routeDbn = r;
            }
        }

        Double ptaKm = (routePta != null && routePta.distanceKm != null) ? routePta.distanceKm : (kmPosts != null ? kmPosts.ptaKm : null);
        Double dbnKm = (routeDbn != null && routeDbn.distanceKm != null) ? routeDbn.distanceKm : (kmPosts != null ? kmPosts.dbnKm : null);

        if (obs.distanceFromOriginKm != null && ptaKm != null && dbnKm != null) {
            double span = dbnKm - ptaKm;
            if (Math.abs(span) >= MIN_CORRIDOR_KM && Math.abs(span) <= MAX_CORRIDOR_KM) {
                double chainage = corridor.CORRIDOR_LENGTH_M * ((obs.distanceFromOriginKm - ptaKm) / span);
                return new ChainageResolution(Math.round(chainage * 10.0) / 10.0, "ROUTE_DISTANCE", null, issues);
            }
            issues.add("IMPLAUSIBLE_KM_POSTS");
        }

        if (obs.atStation && ("PTA".equals(obs.currentStationCode) || "DBN".equals(obs.currentStationCode))) {
            double chainage = corridor.STATIONS.get(obs.currentStationCode).chainage;
            return new ChainageResolution(chainage, "STATION", null, issues);
        }

        return new ChainageResolution(null, "NONE", null, issues);
    }
}
