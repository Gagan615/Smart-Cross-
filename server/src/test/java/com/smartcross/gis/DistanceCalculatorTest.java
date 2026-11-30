package com.smartcross.gis;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class DistanceCalculatorTest {

    @Test
    public void testHaversineDistance() {
        // Patiala (approx 76.398, 30.339) to Dhablan (approx 76.356, 30.339)
        double[] pta = new double[]{76.398417, 30.339583};
        double[] dbn = new double[]{76.356778, 30.339972};

        double dist = DistanceCalculator.haversineDistance(pta, dbn);
        assertTrue(dist > 3500 && dist < 4500, "Distance between PTA and DBN crossings should be ~4km, got: " + dist);
    }

    @Test
    public void testInitialBearing() {
        double[] pta = new double[]{76.398417, 30.339583};
        double[] dbn = new double[]{76.356778, 30.339972};

        double bearing = DistanceCalculator.calculateBearing(pta, dbn);
        // Westward bearing is around 270 degrees
        assertTrue(bearing >= 260 && bearing <= 280, "Bearing west should be approx 270 degrees, got: " + bearing);
    }

    @Test
    public void testPolylineLength() {
        List<double[]> line = List.of(
                new double[]{76.0, 30.0},
                new double[]{76.0, 30.01},
                new double[]{76.0, 30.02}
        );
        double len = DistanceCalculator.calculatePolylineLength(line);
        assertTrue(len > 2000 && len < 2500, "Two 0.01 lat steps should be ~2.2km, got: " + len);
    }
}
