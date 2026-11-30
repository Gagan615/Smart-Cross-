package com.smartcross.config;

import java.util.Map;
import java.util.Set;

public final class Constants {
    private Constants() {}

    public static final class GateStatus {
        public static final String OPEN = "OPEN";
        public static final String CLOSING_SOON = "CLOSING_SOON";
        public static final String CLOSED = "CLOSED";
        public static final String OPENING_SOON = "OPENING_SOON";
        public static final String UNKNOWN = "UNKNOWN";

        public static final Map<String, Integer> SEVERITY = Map.of(
            UNKNOWN, -1,
            OPEN, 0,
            OPENING_SOON, 1,
            CLOSING_SOON, 2,
            CLOSED, 3
        );
    }

    public static final class PredictionSource {
        public static final String LIVE_POSITION = "LIVE_POSITION";
        public static final String LATEST_OBSERVATION = "LATEST_OBSERVATION";
        public static final String TIMETABLE_WITH_DELAY = "TIMETABLE_WITH_DELAY";
        public static final String HISTORICAL_AVERAGE = "HISTORICAL_AVERAGE";
        public static final String TIMETABLE_ESTIMATE = "TIMETABLE_ESTIMATE";
        public static final String UNKNOWN = "UNKNOWN";

        public static final Map<String, Integer> LEVEL = Map.of(
            LIVE_POSITION, 1,
            LATEST_OBSERVATION, 2,
            TIMETABLE_WITH_DELAY, 3,
            HISTORICAL_AVERAGE, 4,
            TIMETABLE_ESTIMATE, 5,
            UNKNOWN, 6
        );

        public static final Set<String> POSITIONAL = Set.of(LIVE_POSITION, LATEST_OBSERVATION);
    }

    public static final class Confidence {
        public static final String HIGH = "HIGH";
        public static final String MEDIUM = "MEDIUM";
        public static final String LOW = "LOW";
        public static final String NONE = "NONE";

        public static final Map<String, Integer> RANK = Map.of(
            NONE, 0,
            LOW, 1,
            MEDIUM, 2,
            HIGH, 3
        );
    }

    public static final class Direction {
        public static final String PATIALA_TO_DHABLAN = "PATIALA_TO_DHABLAN";
        public static final String DHABLAN_TO_PATIALA = "DHABLAN_TO_PATIALA";
        public static final String UNKNOWN = "UNKNOWN";
    }

    public static final class Mode {
        public static final String LIVE = "LIVE";
        public static final String SIMULATION = "SIMULATION";
    }

    public static final class AlertType {
        public static final String GATE_STATUS_CHANGE = "GATE_STATUS_CHANGE";
        public static final String GROUPED_CLOSURE = "GROUPED_CLOSURE";
        public static final String SYSTEM_WARNING = "SYSTEM_WARNING";
    }

    public static final class AlertSeverity {
        public static final String INFO = "INFO";
        public static final String WARNING = "WARNING";
        public static final String CRITICAL = "CRITICAL";
        public static final String SUCCESS = "SUCCESS";
    }

    public static final class SocketEvents {
        public static final String SNAPSHOT = "corridor:snapshot";
        public static final String TRAIN_UPDATE = "train:update";
        public static final String PHATAK_UPDATE = "phatak:update";
        public static final String GATE_STATUS_CHANGE = "gate:status-change";
        public static final String ALERT_NEW = "alert:new";
        public static final String SYSTEM_STATUS = "system:status";
    }
}
