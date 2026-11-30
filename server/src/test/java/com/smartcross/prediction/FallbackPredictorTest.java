package com.smartcross.prediction;

import com.smartcross.config.Constants;
import com.smartcross.config.CorridorConfig;
import com.smartcross.settings.Thresholds;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class FallbackPredictorTest {

    private FallbackPredictor predictor;
    private Thresholds thresholds;
    private CorridorConfig corridor;

    @BeforeEach
    public void setup() {
        corridor = new CorridorConfig();
        predictor = new FallbackPredictor(corridor);
        thresholds = new Thresholds();
    }

    @Test
    public void testLevel1LiveSpeedPrediction() {
        FallbackPredictor.TrainState state = new FallbackPredictor.TrainState();
        state.trainNumber = "14736";
        state.direction = Constants.Direction.PATIALA_TO_DHABLAN;

        Instant now = Instant.now();
        FallbackPredictor.Observation obs = new FallbackPredictor.Observation();
        obs.chainage = 100.0;
        obs.speedKmh = 50.0;
        obs.observedAt = now;
        state.lastObservation = obs;

        FallbackPredictor.TrainPredictionResult res = predictor.predictTrain(state, now, thresholds);

        assertNotNull(res);
        assertEquals(1, res.level, "Recent observation with speed should produce LEVEL 1 prediction");
        assertEquals(Constants.PredictionSource.LIVE_POSITION, res.source);
        assertFalse(res.predictions.isEmpty());

        var p = res.predictions.get(0);
        assertNotNull(p.etaSeconds);
        assertTrue(p.etaSeconds > 0);
    }

    @Test
    public void testLevel5SyntheticFallbackWhenNoData() {
        FallbackPredictor.TrainState state = new FallbackPredictor.TrainState();
        state.trainNumber = "99999";
        state.direction = Constants.Direction.PATIALA_TO_DHABLAN;

        Instant now = Instant.now();
        FallbackPredictor.CorridorTiming timing = new FallbackPredictor.CorridorTiming();
        timing.direction = Constants.Direction.PATIALA_TO_DHABLAN;
        timing.entryTime = now.plusSeconds(300);
        timing.exitTime = now.plusSeconds(1800);
        timing.runsOnDate = true;
        state.timing = timing;

        FallbackPredictor.TrainPredictionResult res = predictor.predictTrain(state, now, thresholds);

        assertNotNull(res);
        assertEquals(5, res.level, "Scheduled timetable only should produce LEVEL 5 prediction");
        assertEquals(Constants.PredictionSource.TIMETABLE_ESTIMATE, res.source);
        assertEquals(Constants.Confidence.LOW, res.confidence);
    }

    @Test
    public void testLevel6UnknownWhenNoTimetableAndNoPosition() {
        FallbackPredictor.TrainState state = new FallbackPredictor.TrainState();
        state.trainNumber = "99999";
        state.direction = Constants.Direction.PATIALA_TO_DHABLAN;

        Instant now = Instant.now();
        FallbackPredictor.TrainPredictionResult res = predictor.predictTrain(state, now, thresholds);

        assertNotNull(res);
        assertEquals(6, res.level, "Missing observation and missing timetable should produce LEVEL 6 unknown");
        assertEquals(Constants.PredictionSource.UNKNOWN, res.source);
    }
}
