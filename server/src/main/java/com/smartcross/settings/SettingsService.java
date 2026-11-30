package com.smartcross.settings;

import com.smartcross.model.AuditLog;
import com.smartcross.model.SystemSetting;
import com.smartcross.repository.InMemoryStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

@Service
public class SettingsService {

    public static class SettingBound {
        public final double min;
        public final double max;
        public final String description;

        public SettingBound(double min, double max, String description) {
            this.min = min;
            this.max = max;
            this.description = description;
        }
    }

    public static final Map<String, SettingBound> BOUNDS = new LinkedHashMap<>();
    static {
        BOUNDS.put("CLOSING_SOON_THRESHOLD_MINUTES", new SettingBound(1, 60, "Predict CLOSING_SOON when ETA is at or below this many minutes"));
        BOUNDS.put("CLOSED_DISTANCE_METERS", new SettingBound(100, 5000, "Predict CLOSED when a moving train is within this along-track distance"));
        BOUNDS.put("CLOSED_ETA_MINUTES", new SettingBound(0.5, 10, "Predict CLOSED when ETA is at or below this many minutes"));
        BOUNDS.put("CLEARANCE_DISTANCE_METERS", new SettingBound(0, 2000, "Distance the train tail must be past the crossing before reopening"));
        BOUNDS.put("CLEARANCE_BUFFER_SECONDS", new SettingBound(0, 600, "Extra time after clearance before OPEN is predicted"));
        BOUNDS.put("TRAIN_LENGTH_METERS", new SettingBound(50, 1500, "Assumed train length"));
        BOUNDS.put("BACK_TO_BACK_GAP_SECONDS", new SettingBound(0, 900, "Keep CLOSED if the next train closes within this gap after reopening"));
        BOUNDS.put("STALE_DATA_THRESHOLD_SECONDS", new SettingBound(30, 3600, "Position older than this is treated as stale (dead reckoning)"));
        BOUNDS.put("MAX_DEAD_RECKONING_SECONDS", new SettingBound(60, 7200, "Maximum age of a position used for dead reckoning"));
        BOUNDS.put("RECENT_DELAY_VALIDITY_MINUTES", new SettingBound(5, 1440, "How long an observed delay is used for timetable predictions"));
        BOUNDS.put("PREDICTION_LOOKAHEAD_MINUTES", new SettingBound(10, 720, "Trains expected within this window are tracked"));
        BOUNDS.put("SCHEDULE_UNCERTAINTY_MINUTES", new SettingBound(0, 60, "Window after a scheduled passage during which it is still 'due'"));
        BOUNDS.put("MIN_HISTORICAL_SAMPLES", new SettingBound(2, 100, "Minimum observed passages required for historical averages"));
        BOUNDS.put("DEFAULT_CORRIDOR_SPEED_KMH", new SettingBound(10, 130, "Speed assumed when no speed data is available"));
        BOUNDS.put("MIN_EFFECTIVE_SPEED_KMH", new SettingBound(1, 60, "Lower bound for effective speed (avoids division by zero)"));
        BOUNDS.put("MAX_TRAIN_SPEED_KMH", new SettingBound(30, 200, "Upper bound for effective speed (outlier rejection)"));
        BOUNDS.put("DOWNGRADE_CONFIRM_SECONDS", new SettingBound(0, 300, "A less severe state must persist this long before it is shown"));
        BOUNDS.put("ALERT_COOLDOWN_SECONDS", new SettingBound(0, 86400, "Identical alerts are suppressed for this long"));
    }

    private final InMemoryStore store;
    private final Thresholds defaults = new Thresholds();
    private volatile Thresholds cache = new Thresholds();
    private volatile List<String> monitoredCache = new ArrayList<>();
    private final Set<BiConsumer<String, Object>> listeners = ConcurrentHashMap.newKeySet();

    public SettingsService(InMemoryStore store) {
        this.store = store;
    }

    @PostConstruct
    public void init() {
        load();
    }

    public synchronized Thresholds load() {
        Thresholds t = defaults.copy();
        List<String> monitored = List.of("14736", "14508", "54552", "14815", "54551", "14816", "14507", "14526");
        try {
            List<SystemSetting> docs = store.findAllSystemSettings();
            for (SystemSetting d : docs) {
                if (BOUNDS.containsKey(d.getKey()) && d.getValue() != null) {
                    try {
                        double v = Double.parseDouble(d.getValue().toString());
                        applyField(t, d.getKey(), v);
                    } catch (Exception ignored) {}
                }
                if ("MONITORED_TRAIN_NUMBERS".equals(d.getKey()) && d.getValue() instanceof List<?> l) {
                    List<String> list = new ArrayList<>();
                    for (Object o : l) list.add(String.valueOf(o));
                    monitored = list;
                }
            }
        } catch (Exception ignored) {}
        this.cache = t;
        this.monitoredCache = new ArrayList<>(monitored);
        return t;
    }

    private void applyField(Thresholds t, String key, double v) {
        switch (key) {
            case "CLOSING_SOON_THRESHOLD_MINUTES" -> t.CLOSING_SOON_THRESHOLD_MINUTES = v;
            case "CLOSED_DISTANCE_METERS" -> t.CLOSED_DISTANCE_METERS = v;
            case "CLOSED_ETA_MINUTES" -> t.CLOSED_ETA_MINUTES = v;
            case "CLEARANCE_DISTANCE_METERS" -> t.CLEARANCE_DISTANCE_METERS = v;
            case "CLEARANCE_BUFFER_SECONDS" -> t.CLEARANCE_BUFFER_SECONDS = v;
            case "TRAIN_LENGTH_METERS" -> t.TRAIN_LENGTH_METERS = v;
            case "BACK_TO_BACK_GAP_SECONDS" -> t.BACK_TO_BACK_GAP_SECONDS = v;
            case "STALE_DATA_THRESHOLD_SECONDS" -> t.STALE_DATA_THRESHOLD_SECONDS = v;
            case "MAX_DEAD_RECKONING_SECONDS" -> t.MAX_DEAD_RECKONING_SECONDS = v;
            case "RECENT_DELAY_VALIDITY_MINUTES" -> t.RECENT_DELAY_VALIDITY_MINUTES = v;
            case "PREDICTION_LOOKAHEAD_MINUTES" -> t.PREDICTION_LOOKAHEAD_MINUTES = v;
            case "SCHEDULE_UNCERTAINTY_MINUTES" -> t.SCHEDULE_UNCERTAINTY_MINUTES = v;
            case "MIN_HISTORICAL_SAMPLES" -> t.MIN_HISTORICAL_SAMPLES = (int) v;
            case "DEFAULT_CORRIDOR_SPEED_KMH" -> t.DEFAULT_CORRIDOR_SPEED_KMH = v;
            case "MIN_EFFECTIVE_SPEED_KMH" -> t.MIN_EFFECTIVE_SPEED_KMH = v;
            case "MAX_TRAIN_SPEED_KMH" -> t.MAX_TRAIN_SPEED_KMH = v;
            case "DOWNGRADE_CONFIRM_SECONDS" -> t.DOWNGRADE_CONFIRM_SECONDS = v;
            case "ALERT_COOLDOWN_SECONDS" -> t.ALERT_COOLDOWN_SECONDS = v;
        }
    }

    public Thresholds thresholds() {
        return cache;
    }

    public Thresholds getThresholds() {
        return thresholds();
    }

    public List<String> monitoredTrains() {
        return monitoredCache;
    }

    public List<String> getMonitoredTrains() {
        return monitoredTrains();
    }

    public void onChange(BiConsumer<String, Object> listener) {
        listeners.add(listener);
    }

    public Map<String, Object> describe() {
        Thresholds t = thresholds();
        List<Map<String, Object>> list = new ArrayList<>();
        for (Map.Entry<String, SettingBound> e : BOUNDS.entrySet()) {
            String key = e.getKey();
            SettingBound b = e.getValue();
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("key", key);
            item.put("value", getFieldValue(t, key));
            item.put("default", getFieldValue(defaults, key));
            item.put("min", b.min);
            item.put("max", b.max);
            item.put("description", b.description);
            list.add(item);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("thresholds", list);
        out.put("monitoredTrains", monitoredTrains());
        out.put("note", "These are software prediction thresholds, not verified physical gate timings.");
        return out;
    }

    private Object getFieldValue(Thresholds t, String key) {
        return switch (key) {
            case "CLOSING_SOON_THRESHOLD_MINUTES" -> t.CLOSING_SOON_THRESHOLD_MINUTES;
            case "CLOSED_DISTANCE_METERS" -> t.CLOSED_DISTANCE_METERS;
            case "CLOSED_ETA_MINUTES" -> t.CLOSED_ETA_MINUTES;
            case "CLEARANCE_DISTANCE_METERS" -> t.CLEARANCE_DISTANCE_METERS;
            case "CLEARANCE_BUFFER_SECONDS" -> t.CLEARANCE_BUFFER_SECONDS;
            case "TRAIN_LENGTH_METERS" -> t.TRAIN_LENGTH_METERS;
            case "BACK_TO_BACK_GAP_SECONDS" -> t.BACK_TO_BACK_GAP_SECONDS;
            case "STALE_DATA_THRESHOLD_SECONDS" -> t.STALE_DATA_THRESHOLD_SECONDS;
            case "MAX_DEAD_RECKONING_SECONDS" -> t.MAX_DEAD_RECKONING_SECONDS;
            case "RECENT_DELAY_VALIDITY_MINUTES" -> t.RECENT_DELAY_VALIDITY_MINUTES;
            case "PREDICTION_LOOKAHEAD_MINUTES" -> t.PREDICTION_LOOKAHEAD_MINUTES;
            case "SCHEDULE_UNCERTAINTY_MINUTES" -> t.SCHEDULE_UNCERTAINTY_MINUTES;
            case "MIN_HISTORICAL_SAMPLES" -> t.MIN_HISTORICAL_SAMPLES;
            case "DEFAULT_CORRIDOR_SPEED_KMH" -> t.DEFAULT_CORRIDOR_SPEED_KMH;
            case "MIN_EFFECTIVE_SPEED_KMH" -> t.MIN_EFFECTIVE_SPEED_KMH;
            case "MAX_TRAIN_SPEED_KMH" -> t.MAX_TRAIN_SPEED_KMH;
            case "DOWNGRADE_CONFIRM_SECONDS" -> t.DOWNGRADE_CONFIRM_SECONDS;
            case "ALERT_COOLDOWN_SECONDS" -> t.ALERT_COOLDOWN_SECONDS;
            default -> 0.0;
        };
    }

    public synchronized Map<String, Object> update(String key, Object value, String actor) {
        if ("MONITORED_TRAIN_NUMBERS".equals(key)) {
            if (!(value instanceof List<?> l) || l.size() > 100) {
                throw new IllegalArgumentException("MONITORED_TRAIN_NUMBERS must be an array of up to 100 train numbers");
            }
            List<String> distinct = new ArrayList<>();
            for (Object o : l) {
                String s = String.valueOf(o).trim();
                if (!distinct.contains(s)) distinct.add(s);
            }
            value = distinct;
        } else if (BOUNDS.containsKey(key)) {
            double v = Double.parseDouble(String.valueOf(value));
            SettingBound b = BOUNDS.get(key);
            if (v < b.min || v > b.max) {
                throw new IllegalArgumentException(key + " must be a number between " + b.min + " and " + b.max);
            }
            value = v;
        } else {
            throw new IllegalArgumentException("Unknown setting: " + key);
        }

        SystemSetting setting = new SystemSetting(key, value, BOUNDS.containsKey(key) ? BOUNDS.get(key).description : "Monitored train numbers", actor);
        store.saveSystemSetting(setting);

        AuditLog log = new AuditLog();
        log.setCategory("ADMIN_ACTION");
        log.setAction("UPDATE_SETTING");
        log.setActor(actor);
        log.setDetails(Map.of("key", key, "value", value));
        store.saveAuditLog(log);

        load();
        for (var fn : listeners) fn.accept(key, value);
        return describe();
    }

    public synchronized Map<String, Object> reset(String key, String actor) {
        if (!BOUNDS.containsKey(key) && !"MONITORED_TRAIN_NUMBERS".equals(key)) {
            throw new IllegalArgumentException("Unknown setting: " + key);
        }
        store.deleteSystemSetting(key);

        AuditLog log = new AuditLog();
        log.setCategory("ADMIN_ACTION");
        log.setAction("RESET_SETTING");
        log.setActor(actor);
        log.setDetails(Map.of("key", key));
        store.saveAuditLog(log);

        load();
        for (var fn : listeners) fn.accept(key, null);
        return describe();
    }
}
