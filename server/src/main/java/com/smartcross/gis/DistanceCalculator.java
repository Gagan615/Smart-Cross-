package com.smartcross.gis;

import java.util.List;

public final class DistanceCalculator {
    private DistanceCalculator() {}

    public static final double EARTH_RADIUS_METERS = 6371000.0;

    /**
     * Calculates Haversine great-circle distance between two [lon, lat] coordinates in meters.
     * @param coord1 [lon1, lat1]
     * @param coord2 [lon2, lat2]
     * @return Distance in meters, rounded to 0.1m
     */
    public static double haversineDistance(double[] coord1, double[] coord2) {
        double lon1 = coord1[0];
        double lat1 = coord1[1];
        double lon2 = coord2[0];
        double lat2 = coord2[1];

        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);

        double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0) +
                   Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
                   Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);

        double c = 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a));

        return Math.round(EARTH_RADIUS_METERS * c * 10.0) / 10.0;
    }

    /**
     * Calculates initial bearing from coord1 to coord2 in degrees (0 - 360).
     */
    public static double calculateBearing(double[] coord1, double[] coord2) {
        double lon1 = coord1[0];
        double lat1 = coord1[1];
        double lon2 = coord2[0];
        double lat2 = coord2[1];

        double phi1 = Math.toRadians(lat1);
        double phi2 = Math.toRadians(lat2);
        double deltaLambda = Math.toRadians(lon2 - lon1);

        double y = Math.sin(deltaLambda) * Math.cos(phi2);
        double x = Math.cos(phi1) * Math.sin(phi2) -
                   Math.sin(phi1) * Math.cos(phi2) * Math.cos(deltaLambda);

        double theta = Math.atan2(y, x);
        return (Math.toDegrees(theta) + 360.0) % 360.0;
    }

    /**
     * Calculates the total length of a polyline in meters.
     */
    public static double calculatePolylineLength(List<double[]> polyline) {
        if (polyline == null || polyline.size() < 2) return 0.0;
        double total = 0.0;
        for (int i = 0; i < polyline.size() - 1; i++) {
            total += haversineDistance(polyline.get(i), polyline.get(i + 1));
        }
        return Math.round(total * 10.0) / 10.0;
    }
}
