package com.smartcross.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartcross.gis.RouteGeometryProcessor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.util.*;

@Component
public class CorridorConfig {

    public static class Crossing {
        public int number;
        public String name;
        public double lat;
        public double lon;
        public Map<String, String> dms;
        public String group;
        public double chainage;
        public double offTrackMeters;
        public double[] snappedPoint;
        public List<Double> coordinates;

        public Crossing(int number, String name, double lat, double lon, Map<String, String> dms, String group) {
            this.number = number;
            this.name = name;
            this.lat = lat;
            this.lon = lon;
            this.dms = dms;
            this.group = group;
            this.coordinates = List.of(lon, lat);
        }
    }

    public static class Station {
        public String code;
        public String name;
        public double[] coordinates;
        public double chainage;

        public Station(String code, String name, double[] coordinates, double chainage) {
            this.code = code;
            this.name = name;
            this.coordinates = coordinates;
            this.chainage = chainage;
        }
    }

    public static class Group {
        public String id;
        public String name;
        public List<Integer> crossings;

        public Group(String id, String name, List<Integer> crossings) {
            this.id = id;
            this.name = name;
            this.crossings = crossings;
        }
    }

    public static class DirectionInfo {
        public String key;
        public String label;
        public String shortCode;
        public int sign;
        public String from;
        public String to;

        public DirectionInfo(String key, String label, String shortCode, int sign, String from, String to) {
            this.key = key;
            this.label = label;
            this.shortCode = shortCode;
            this.sign = sign;
            this.from = from;
            this.to = to;
        }
    }

    public static class CorridorEnds {
        public double entry;
        public double exit;

        public CorridorEnds(double entry, double exit) {
            this.entry = entry;
            this.exit = exit;
        }
    }

    public static class ChainageResult {
        public double chainage;
        public double offTrackMeters;
        public double[] snapped;

        public ChainageResult(double chainage, double offTrackMeters, double[] snapped) {
            this.chainage = chainage;
            this.offTrackMeters = offTrackMeters;
            this.snapped = snapped;
        }
    }

    public static final Map<String, DirectionInfo> DIRECTIONS = new LinkedHashMap<>();
    public static final List<Crossing> CROSSINGS = new ArrayList<>();
    public static final List<Group> GROUPS = new ArrayList<>();
    public static final Map<String, Station> STATIONS = new LinkedHashMap<>();

    public static List<double[]> corridorTrack = new ArrayList<>();
    public static List<double[]> eastOfPta = new ArrayList<>();
    public static List<double[]> westBeyondDbn = new ArrayList<>();
    public static List<double[]> REGIONAL_LINE = new ArrayList<>();
    public static List<Double> REGIONAL_CUM = new ArrayList<>();
    public static List<Double> CORRIDOR_CUM = new ArrayList<>();
    public static double CORRIDOR_LENGTH_M;
    public static double PTA_OFFSET;
    public static String trackSource = "OpenStreetMap";

    public static final double[][] COARSE_EAST_FROM_OSM_END = {
        {76.475, 30.38}, {76.515, 30.415}, {76.554, 30.449}, {76.5941, 30.4839}
    };
    public static final double[][] COARSE_WEST_FROM_OSM_END = {
        {76.151, 30.375}, {76.01, 30.372}, {75.867, 30.368}
    };

    static {
        DIRECTIONS.put(Constants.Direction.PATIALA_TO_DHABLAN,
            new DirectionInfo(Constants.Direction.PATIALA_TO_DHABLAN, "Patiala → Dhablan", "PTA→DBN", 1, "PTA", "DBN"));
        DIRECTIONS.put(Constants.Direction.DHABLAN_TO_PATIALA,
            new DirectionInfo(Constants.Direction.DHABLAN_TO_PATIALA, "Dhablan → Patiala", "DBN→PTA", -1, "DBN", "PTA"));

        initStatic();
    }

    public CorridorConfig() {
    }

    public static void initStatic() {
        loadTrackJson();
        buildRegionalLine();
        initCrossings();
        initStations();
        initGroups();
    }

    private static void loadTrackJson() {
        try {
            ObjectMapper mapper = new ObjectMapper();
            InputStream is = new ClassPathResource("data/corridorTrack.json").getInputStream();
            JsonNode root = mapper.readTree(is);

            corridorTrack = readPoints(root.get("corridor"));
            eastOfPta = readPoints(root.get("eastOfPta"));
            westBeyondDbn = readPoints(root.get("westBeyondDbn"));
            if (root.has("source")) trackSource = root.get("source").asText();
        } catch (Exception e) {
            throw new RuntimeException("Failed to load corridorTrack.json", e);
        }
    }

    private static List<double[]> readPoints(JsonNode node) {
        List<double[]> list = new ArrayList<>();
        if (node != null && node.isArray()) {
            for (JsonNode pt : node) {
                list.add(new double[]{pt.get(0).asDouble(), pt.get(1).asDouble()});
            }
        }
        return list;
    }

    private static void buildRegionalLine() {
        List<double[]> eastPart = new ArrayList<>();
        for (int i = COARSE_EAST_FROM_OSM_END.length - 1; i >= 0; i--) {
            eastPart.add(COARSE_EAST_FROM_OSM_END[i]);
        }
        for (int i = eastOfPta.size() - 1; i >= 0; i--) {
            eastPart.add(eastOfPta.get(i));
        }

        List<double[]> westPart = new ArrayList<>();
        for (int i = 1; i < westBeyondDbn.size(); i++) {
            westPart.add(westBeyondDbn.get(i));
        }
        for (double[] pt : COARSE_WEST_FROM_OSM_END) {
            westPart.add(pt);
        }

        REGIONAL_LINE = new ArrayList<>();
        for (int i = 0; i < eastPart.size() - 1; i++) {
            REGIONAL_LINE.add(eastPart.get(i));
        }
        REGIONAL_LINE.addAll(corridorTrack);
        REGIONAL_LINE.addAll(westPart);

        REGIONAL_CUM = RouteGeometryProcessor.cumulativeDistances(REGIONAL_LINE);
        int ptaIndex = eastPart.size() - 1;
        PTA_OFFSET = REGIONAL_CUM.get(ptaIndex);

        CORRIDOR_CUM = RouteGeometryProcessor.cumulativeDistances(corridorTrack);
        CORRIDOR_LENGTH_M = CORRIDOR_CUM.get(CORRIDOR_CUM.size() - 1);
    }

    public static ChainageResult chainageOf(double[] coordinates) {
        RouteGeometryProcessor.TrackProjection proj = RouteGeometryProcessor.projectPointOnTrack(coordinates, REGIONAL_LINE, REGIONAL_CUM);
        double chainage = Math.round((proj.distanceAlongRouteMeters - PTA_OFFSET) * 10.0) / 10.0;
        return new ChainageResult(chainage, proj.distanceFromTrackMeters, proj.nearestPoint);
    }

    public static double[] pointAtChainage(double chainage) {
        return RouteGeometryProcessor.pointAtDistance(REGIONAL_LINE, chainage + PTA_OFFSET, REGIONAL_CUM);
    }

    public static double headingAtChainage(double chainage, String direction) {
        double b = RouteGeometryProcessor.bearingAtDistance(REGIONAL_LINE, chainage + PTA_OFFSET, REGIONAL_CUM);
        return Constants.Direction.DHABLAN_TO_PATIALA.equals(direction) ? (b + 180.0) % 360.0 : b;
    }

    private static void initCrossings() {
        List<Crossing> raw = List.of(
            new Crossing(19, "Station Approach", 30.339583, 76.398417, Map.of("lat", "30°20'22.5\"N", "lon", "76°23'54.3\"E"), "A"),
            new Crossing(20, "Sirhind Road", 30.339667, 76.392583, Map.of("lat", "30°20'22.8\"N", "lon", "76°23'33.3\"E"), "A"),
            new Crossing(23, "Model Town Extension", 30.340222, 76.366583, Map.of("lat", "30°20'24.8\"N", "lon", "76°21'59.7\"E"), "B"),
            new Crossing(24, "Dhablan Approach", 30.339972, 76.356778, Map.of("lat", "30°20'23.9\"N", "lon", "76°21'24.4\"E"), "B")
        );

        CROSSINGS.clear();
        for (Crossing c : raw) {
            ChainageResult cr = chainageOf(new double[]{c.lon, c.lat});
            c.chainage = cr.chainage;
            c.offTrackMeters = cr.offTrackMeters;
            c.snappedPoint = cr.snapped;
            CROSSINGS.add(c);
        }
        CROSSINGS.sort(Comparator.comparingDouble(c -> c.chainage));
    }

    private static void initStations() {
        STATIONS.put("PTA", new Station("PTA", "Patiala", corridorTrack.get(0), 0.0));
        STATIONS.put("DBN", new Station("DBN", "Dhablan", corridorTrack.get(corridorTrack.size() - 1), Math.round(CORRIDOR_LENGTH_M * 10.0) / 10.0));
    }

    private static void initGroups() {
        GROUPS.clear();
        GROUPS.add(new Group("A", "Group A (Phatak 19 & 20)", List.of(19, 20)));
        GROUPS.add(new Group("B", "Group B (Phatak 23 & 24)", List.of(23, 24)));
    }

    public static Crossing getCrossing(int number) {
        for (Crossing c : CROSSINGS) {
            if (c.number == number) return c;
        }
        return null;
    }

    public static List<Crossing> crossingOrder(String direction) {
        List<Crossing> list = new ArrayList<>(CROSSINGS);
        if (Constants.Direction.DHABLAN_TO_PATIALA.equals(direction)) {
            Collections.reverse(list);
        }
        return list;
    }

    public static double distanceAhead(double trainChainage, double targetChainage, String direction) {
        DirectionInfo d = DIRECTIONS.get(direction);
        int sign = d != null ? d.sign : 0;
        return (targetChainage - trainChainage) * sign;
    }

    public static CorridorEnds corridorEnds(String direction) {
        if (Constants.Direction.DHABLAN_TO_PATIALA.equals(direction)) {
            return new CorridorEnds(STATIONS.get("DBN").chainage, STATIONS.get("PTA").chainage);
        } else {
            return new CorridorEnds(STATIONS.get("PTA").chainage, STATIONS.get("DBN").chainage);
        }
    }

    public static Map<String, Object> geometryForClient() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("corridor", corridorTrack);
        map.put("regional", REGIONAL_LINE);
        map.put("corridorLengthMeters", Math.round(CORRIDOR_LENGTH_M));
        map.put("source", trackSource);
        return map;
    }
}
