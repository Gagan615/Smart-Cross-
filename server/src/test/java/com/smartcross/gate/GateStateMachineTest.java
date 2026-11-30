package com.smartcross.gate;

import com.smartcross.config.Constants;
import com.smartcross.prediction.FallbackPredictor;
import com.smartcross.settings.Thresholds;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class GateStateMachineTest {

    private GateStateMachine gsm;
    private Thresholds thresholds;

    @BeforeEach
    public void setup() {
        gsm = new GateStateMachine();
        thresholds = new Thresholds();
    }

    @Test
    public void testInitialStateIsUnknown() {
        GateStateMachine.GateStatusInfo info = gsm.get(19);
        assertNotNull(info);
        assertEquals(Constants.GateStatus.UNKNOWN, info.state);
    }

    @Test
    public void testTransitionToClosedWhenTrainClose() {
        Instant now = Instant.now();
        FallbackPredictor.SingleCrossingPrediction controlling = new FallbackPredictor.SingleCrossingPrediction();
        controlling.trainNumber = "12345";
        controlling.source = Constants.PredictionSource.LIVE_POSITION;
        controlling.confidence = Constants.Confidence.HIGH;

        GateStateMachine.CrossingAggregate agg = new GateStateMachine.CrossingAggregate(
                Constants.GateStatus.CLOSED,
                "500m ahead",
                controlling,
                List.of()
        );

        GateStateMachine.Transition tr = gsm.apply(19, agg, now, thresholds);

        assertNotNull(tr);
        assertEquals(Constants.GateStatus.CLOSED, tr.newStatus);
        assertEquals("12345", tr.trainNumber);
        assertEquals(Constants.GateStatus.CLOSED, gsm.get(19).state);
    }

    @Test
    public void testAntiFlapHysteresisDowngradeConfirm() {
        Instant now = Instant.now();
        FallbackPredictor.SingleCrossingPrediction controlling = new FallbackPredictor.SingleCrossingPrediction();
        controlling.trainNumber = "12345";
        controlling.source = Constants.PredictionSource.LIVE_POSITION;
        controlling.confidence = Constants.Confidence.HIGH;

        GateStateMachine.CrossingAggregate aggClosed = new GateStateMachine.CrossingAggregate(
                Constants.GateStatus.CLOSED,
                "Approaching",
                controlling,
                List.of()
        );
        gsm.apply(19, aggClosed, now, thresholds);

        // Immediately propose OPEN within DOWNGRADE_CONFIRM_SECONDS
        GateStateMachine.CrossingAggregate aggOpen = new GateStateMachine.CrossingAggregate(
                Constants.GateStatus.OPEN,
                "Clear",
                null,
                List.of()
        );
        GateStateMachine.Transition tr2 = gsm.apply(19, aggOpen, now.plusSeconds(2), thresholds);
        // Hysteresis prevents immediate transition from CLOSED to OPEN within 2s
        assertNull(tr2, "Immediate downgrade from CLOSED to OPEN should be dampened by hysteresis");
        assertEquals(Constants.GateStatus.CLOSED, gsm.get(19).state);

        // After confirm period (e.g. 15s later)
        GateStateMachine.Transition tr3 = gsm.apply(19, aggOpen, now.plusSeconds(15), thresholds);
        assertNotNull(tr3);
        assertEquals(Constants.GateStatus.OPEN, tr3.newStatus);
        assertEquals(Constants.GateStatus.OPEN, gsm.get(19).state);
    }
}
