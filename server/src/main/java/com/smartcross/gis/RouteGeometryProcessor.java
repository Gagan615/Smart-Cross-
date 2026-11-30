package com.smartcross.gis;

import java.util.ArrayList;
import java.util.List;

public final class RouteGeometryProcessor {
    private RouteGeometryProcessor() {}

    private static final double DEG = Math.PI / 180.0;

    public static class SegmentProjection {
        public final double[] point;
        public final double t;

        public SegmentProjection(double[] point, double t) {
            this.point = point;
            this.t = t;
        }
    }

    public static class TrackProjection {
        public final double[] nearestPoint;
        public final double distanceFromTrackMeters;
        public final double distanceAlongRouteMeters;
        public final int segmentIndex;

        public TrackProjection(double[] nearestPoint, double distanceFromTrackMeters, double distanceAlongRouteMeters, int segmentIndex) {
            this.nearestPoint = nearestPoint;
            this.distanceFromTrackMeters = distanceFromTrackMeters;
            this.distanceAlongRouteMeters = distanceAlongRouteMeters;
            this.segmentIndex = segmentIndex;
        }
    }

    /**
     * Projects point p onto segment [a, b].
     * @return t in [0, 1]
     */
    public static SegmentProjection projectPointOnSegment(double[] p, double[] a, double[] b) {
        double k = Math.cos(((a[1] + b[1]) / 2.0) * DEG);
        double ax = a[0] * k; double ay = a[1];
        double bx = b[0] * k; double by = b[1];
        double px = p[0] * k; double py = p[1];
        double dx = bx - ax; double dy = by - ay;
        double len2 = dx * dx + dy * dy;
        if (len2 == 0) return new SegmentProjection(new double[]{a[0], a[1]}, 0.0);
        double t = ((px - ax) * dx + (py - ay) * dy) / len2;
        t = Math.max(0.0, Math.min(1.0, t));
        return new SegmentProjection(new double[]{a[0] + t * (b[0] - a[0]), a[1] + t * (b[1] - a[1])}, t);
    }

    /** Cumulative distance (metres) at every vertex of a polyline. */
    public static List<Double> cumulativeDistances(List<double[]> polyline) {
        List<Double> cum = new ArrayList<>(polyline.size());
        cum.add(0.0);
        for (int i = 1; i < polyline.size(); i++) {
            cum.add(cum.get(i - 1) + DistanceCalculator.haversineDistance(polyline.get(i - 1), polyline.get(i)));
        }
        return cum;
    }

    public static TrackProjection projectPointOnTrack(double[] point, List<double[]> polyline, List<Double> cum) {
        if (polyline == null || polyline.size() < 2) {
            throw new IllegalArgumentException("Polyline must have at least 2 points");
        }
        List<Double> c = (cum != null) ? cum : cumulativeDistances(polyline);
        double bestD = Double.POSITIVE_INFINITY;
        int bestI = 0;
        double[] bestPt = polyline.get(0);

        for (int i = 0; i < polyline.size() - 1; i++) {
            SegmentProjection pr = projectPointOnSegment(point, polyline.get(i), polyline.get(i + 1));
            double d = DistanceCalculator.haversineDistance(point, pr.point);
            if (d < bestD) {
                bestD = d;
                bestI = i;
                bestPt = pr.point;
            }
        }

        double along = c.get(bestI) + DistanceCalculator.haversineDistance(polyline.get(bestI), bestPt);
        return new TrackProjection(
            new double[]{round6(bestPt[0]), round6(bestPt[1])},
            Math.round(bestD * 10.0) / 10.0,
            Math.round(along * 10.0) / 10.0,
            bestI
        );
    }

    /** Returns the [lon, lat] located distance metres along the polyline (clamped). */
    public static double[] pointAtDistance(List<double[]> polyline, double distance, List<Double> cum) {
        List<Double> c = (cum != null) ? cum : cumulativeDistances(polyline);
        double total = c.get(c.size() - 1);
        double d = Math.max(0.0, Math.min(total, distance));
        int i = 1;
        while (i < c.size() - 1 && c.get(i) < d) i++;
        double segLen = c.get(i) - c.get(i - 1);
        double t = segLen > 0 ? (d - c.get(i - 1)) / segLen : 0.0;
        double[] a = polyline.get(i - 1);
        double[] b = polyline.get(i);
        return new double[]{round6(a[0] + (b[0] - a[0]) * t), round6(a[1] + (b[1] - a[1]) * t)};
    }

    /** Bearing (degrees from north) of the polyline at the given distance. */
    public static double bearingAtDistance(List<double[]> polyline, double distance, List<Double> cum) {
        List<Double> c = (cum != null) ? cum : cumulativeDistances(polyline);
        double d = Math.max(0.0, Math.min(c.get(c.size() - 1), distance));
        int i = 1;
        while (i < c.size() - 1 && c.get(i) < d) i++;
        double[] a = polyline.get(i - 1);
        double[] b = polyline.get(i);
        double y = Math.sin((b[0] - a[0]) * DEG) * Math.cos(b[1] * DEG);
        double x = Math.cos(a[1] * DEG) * Math.sin(b[1] * DEG) -
                   Math.sin(a[1] * DEG) * Math.cos(b[1] * DEG) * Math.cos((b[0] - a[0]) * DEG);
        return (Math.toDegrees(Math.atan2(y, x)) + 360.0) % 360.0;
    }

    public static double round6(double v) {
        return Math.round(v * 1e6) / 1e6;
    }
}
