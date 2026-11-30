package com.smartcross.prediction;

import com.smartcross.settings.Thresholds;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

public class EtaCalculatorTest {

    private final Thresholds thresholds = new Thresholds();

    @Test
    public void testEffectiveSpeedClamp() {
        // When train is stopped (<= 3 km/h), effective speed assumes restart at corridor default
        EtaCalculator.EffectiveSpeedResult stopped = EtaCalculator.effectiveSpeed(0.5, null, null, thresholds);
        assertTrue(stopped.stopped);
        assertEquals(thresholds.DEFAULT_CORRIDOR_SPEED_KMH, stopped.speedKmh, 0.001);

        // When moving train has speed exceeding MAX_TRAIN_SPEED_KMH (200), clamped to max
        EtaCalculator.EffectiveSpeedResult clampedHigh = EtaCalculator.effectiveSpeed(300.0, null, null, thresholds);
        assertEquals(thresholds.MAX_TRAIN_SPEED_KMH, clampedHigh.speedKmh, 0.001);

        // Normal speed within bounds
        EtaCalculator.EffectiveSpeedResult normal = EtaCalculator.effectiveSpeed(60.0, null, null, thresholds);
        assertEquals(60.0, normal.speedKmh, 0.001);
    }

    @Test
    public void testPositionalPrediction() {
        Instant now = Instant.now();
        // Train 1000m away, traveling at 60 km/h (16.666 m/s) -> ETA should be 60 seconds
        EtaCalculator.EffectiveSpeedResult speed = new EtaCalculator.EffectiveSpeedResult(60.0, "MEASURED", false);
        EtaCalculator.CrossingPredictionResult pred = EtaCalculator.positionalCrossingPrediction(1000.0, speed, 0.0, now, thresholds);

        assertNotNull(pred);
        assertEquals(60.0, pred.etaSeconds, 1.0);
        assertEquals(now.plusSeconds(60).getEpochSecond(), pred.predictedArrival.getEpochSecond(), 1);
        assertTrue(pred.predictedClosureStart.isBefore(pred.predictedArrival));
        assertTrue(pred.predictedReopen.isAfter(pred.predictedArrival));
    }
}
