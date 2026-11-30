package com.smartcross.repository;

import com.smartcross.model.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Repository
public class InMemoryStore {

    @Autowired(required = false)
    private MongoTemplate mongoTemplate;

    private final Map<Integer, Phatak> phataks = new ConcurrentHashMap<>();
    private final Map<String, Train> trains = new ConcurrentHashMap<>();
    private final Map<String, TrainSchedule> schedules = new ConcurrentHashMap<>();
    private final Map<String, TrainPhatakMapping> mappings = new ConcurrentHashMap<>();
    private final List<Alert> alerts = Collections.synchronizedList(new ArrayList<>());
    private final List<AuditLog> auditLogs = Collections.synchronizedList(new ArrayList<>());
    private final List<GateEvent> gateEvents = Collections.synchronizedList(new ArrayList<>());
    private final List<HistoricalTrainObservation> historicalObservations = Collections.synchronizedList(new ArrayList<>());
    private final Map<String, NotificationSubscription> subscriptions = new ConcurrentHashMap<>();
    private final Map<String, PhatakPrediction> phatakPredictions = new ConcurrentHashMap<>();
    private final List<Prediction> predictions = Collections.synchronizedList(new ArrayList<>());
    private final List<PredictionEvaluation> predictionEvaluations = Collections.synchronizedList(new ArrayList<>());
    private final Map<String, SystemSetting> systemSettings = new ConcurrentHashMap<>();
    private final List<TrainLiveSnapshot> trainLiveSnapshots = Collections.synchronizedList(new ArrayList<>());
    private volatile boolean mongoFailed = false;

    private boolean isMongoAvailable() {
        if (mongoTemplate == null || mongoFailed) return false;
        try {
            mongoTemplate.getDb().getName();
            return true;
        } catch (Exception e) {
            mongoFailed = true;
            return false;
        }
    }

    public void savePhatak(Phatak phatak) {
        phataks.put(phatak.getNumber(), phatak);
        if (isMongoAvailable()) {
            try { mongoTemplate.save(phatak); } catch (Exception ignored) {}
        }
    }

    public Phatak findPhatakByNumber(int number) {
        if (phataks.containsKey(number)) return phataks.get(number);
        if (isMongoAvailable()) {
            try {
                Phatak p = mongoTemplate.findOne(Query.query(Criteria.where("number").is(number)), Phatak.class);
                if (p != null) phataks.put(number, p);
                return p;
            } catch (Exception ignored) {}
        }
        return null;
    }

    public List<Phatak> findAllPhataks() {
        return new ArrayList<>(phataks.values());
    }

    public void saveTrain(Train train) {
        trains.put(train.getTrainNumber(), train);
        if (isMongoAvailable()) {
            try { mongoTemplate.save(train); } catch (Exception ignored) {}
        }
    }

    public Train findTrainByNumber(String trainNumber) {
        if (trains.containsKey(trainNumber)) return trains.get(trainNumber);
        if (isMongoAvailable()) {
            try {
                Train t = mongoTemplate.findOne(Query.query(Criteria.where("trainNumber").is(trainNumber)), Train.class);
                if (t != null) trains.put(trainNumber, t);
                return t;
            } catch (Exception ignored) {}
        }
        return null;
    }

    public List<Train> findAllTrains() {
        return new ArrayList<>(trains.values());
    }

    public void saveTrainSchedule(TrainSchedule schedule) {
        schedules.put(schedule.getTrainNumber(), schedule);
        if (isMongoAvailable()) {
            try { mongoTemplate.save(schedule); } catch (Exception ignored) {}
        }
    }

    public TrainSchedule findTrainScheduleByNumber(String trainNumber) {
        if (schedules.containsKey(trainNumber)) return schedules.get(trainNumber);
        if (isMongoAvailable()) {
            try {
                TrainSchedule s = mongoTemplate.findOne(Query.query(Criteria.where("trainNumber").is(trainNumber)), TrainSchedule.class);
                if (s != null) schedules.put(trainNumber, s);
                return s;
            } catch (Exception ignored) {}
        }
        return null;
    }

    public void saveTrainPhatakMapping(TrainPhatakMapping mapping) {
        String key = mapping.getTrainNumber() + ":" + mapping.getPhatakNumber();
        mappings.put(key, mapping);
        if (isMongoAvailable()) {
            try { mongoTemplate.save(mapping); } catch (Exception ignored) {}
        }
    }

    public void saveAlert(Alert alert) {
        alerts.add(0, alert);
        if (alerts.size() > 500) alerts.remove(alerts.size() - 1);
        if (isMongoAvailable()) {
            try { mongoTemplate.save(alert); } catch (Exception ignored) {}
        }
    }

    public List<Alert> findAlerts(String mode, Integer phatakNumber, String type, Instant since, int limit) {
        synchronized (alerts) {
            return alerts.stream()
                .filter(a -> mode == null || mode.equals(a.getMode()))
                .filter(a -> phatakNumber == null || a.getPhatakNumbers().contains(phatakNumber))
                .filter(a -> type == null || type.equals(a.getType()))
                .filter(a -> since == null || (a.getCreatedAt() != null && a.getCreatedAt().isAfter(since)))
                .sorted((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()))
                .limit(limit)
                .collect(Collectors.toList());
        }
    }

    public void saveAuditLog(AuditLog log) {
        auditLogs.add(0, log);
        if (auditLogs.size() > 1000) auditLogs.remove(auditLogs.size() - 1);
        if (isMongoAvailable()) {
            try { mongoTemplate.save(log); } catch (Exception ignored) {}
        }
    }

    public List<AuditLog> findAuditLogs(String category, int limit) {
        synchronized (auditLogs) {
            return auditLogs.stream()
                .filter(l -> category == null || category.equals(l.getCategory()))
                .sorted((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()))
                .limit(limit)
                .collect(Collectors.toList());
        }
    }

    public long countAuditLogs(String category, Instant since, Boolean success) {
        synchronized (auditLogs) {
            return auditLogs.stream()
                .filter(l -> category == null || category.equals(l.getCategory()))
                .filter(l -> since == null || (l.getCreatedAt() != null && !l.getCreatedAt().isBefore(since)))
                .filter(l -> success == null || Objects.equals(success, l.getSuccess()))
                .count();
        }
    }

    public void saveGateEvent(GateEvent event) {
        gateEvents.add(0, event);
        if (gateEvents.size() > 1000) gateEvents.remove(gateEvents.size() - 1);
        if (isMongoAvailable()) {
            try { mongoTemplate.save(event); } catch (Exception ignored) {}
        }
    }

    public List<GateEvent> findGateEvents(String mode, Integer phatakNumber, int limit) {
        synchronized (gateEvents) {
            return gateEvents.stream()
                .filter(e -> mode == null || mode.equals(e.getMode()))
                .filter(e -> phatakNumber == null || phatakNumber == e.getPhatakNumber())
                .sorted((a, b) -> b.getTimestamp().compareTo(a.getTimestamp()))
                .limit(limit)
                .collect(Collectors.toList());
        }
    }

    public long countGateEvents(String mode, Instant since) {
        synchronized (gateEvents) {
            return gateEvents.stream()
                .filter(e -> mode == null || mode.equals(e.getMode()))
                .filter(e -> since == null || (e.getTimestamp() != null && !e.getTimestamp().isBefore(since)))
                .count();
        }
    }

    public void saveHistoricalObservation(HistoricalTrainObservation obs) {
        historicalObservations.add(0, obs);
        if (historicalObservations.size() > 2000) historicalObservations.remove(historicalObservations.size() - 1);
        if (isMongoAvailable()) {
            try { mongoTemplate.save(obs); } catch (Exception ignored) {}
        }
    }

    public List<HistoricalTrainObservation> findHistoricalObservations(String mode, String trainNumber, int phatakNumber) {
        synchronized (historicalObservations) {
            return historicalObservations.stream()
                .filter(h -> mode == null || mode.equals(h.getMode()))
                .filter(h -> trainNumber == null || trainNumber.equals(h.getTrainNumber()))
                .filter(h -> phatakNumber == h.getPhatakNumber())
                .collect(Collectors.toList());
        }
    }

    public long countHistoricalObservations(String mode, Instant since) {
        synchronized (historicalObservations) {
            return historicalObservations.stream()
                .filter(h -> mode == null || mode.equals(h.getMode()))
                .filter(h -> since == null || (h.getCreatedAt() != null && !h.getCreatedAt().isBefore(since)))
                .count();
        }
    }

    public void saveSubscription(NotificationSubscription sub) {
        subscriptions.put(sub.getClientId(), sub);
        if (isMongoAvailable()) {
            try { mongoTemplate.save(sub); } catch (Exception ignored) {}
        }
    }

    public NotificationSubscription findSubscription(String clientId) {
        return subscriptions.get(clientId);
    }

    public void savePhatakPrediction(PhatakPrediction pred) {
        String key = pred.getMode() + ":" + pred.getTrainNumber() + ":" + pred.getPhatakNumber();
        phatakPredictions.put(key, pred);
        if (isMongoAvailable()) {
            try { mongoTemplate.save(pred); } catch (Exception ignored) {}
        }
    }

    public void deactivatePhatakPredictions(String mode, String trainNumber) {
        for (PhatakPrediction p : phatakPredictions.values()) {
            if (p.getMode().equals(mode) && (trainNumber == null || p.getTrainNumber().equals(trainNumber))) {
                p.setActive(false);
            }
        }
    }

    public void savePrediction(Prediction pred) {
        predictions.add(pred);
        if (predictions.size() > 5000) predictions.remove(0);
        if (isMongoAvailable()) {
            try { mongoTemplate.save(pred); } catch (Exception ignored) {}
        }
    }

    public List<Prediction> findPredictions(String mode, String serviceDate, String trainNumber, int phatakNumber) {
        synchronized (predictions) {
            return predictions.stream()
                .filter(p -> mode == null || mode.equals(p.getMode()))
                .filter(p -> serviceDate == null || serviceDate.equals(p.getServiceDate()))
                .filter(p -> trainNumber == null || trainNumber.equals(p.getTrainNumber()))
                .filter(p -> phatakNumber == p.getPhatakNumber())
                .collect(Collectors.toList());
        }
    }

    public void savePredictionEvaluation(PredictionEvaluation eval) {
        predictionEvaluations.add(eval);
        if (predictionEvaluations.size() > 5000) predictionEvaluations.remove(0);
        if (isMongoAvailable()) {
            try { mongoTemplate.save(eval); } catch (Exception ignored) {}
        }
    }

    public long countPredictionEvaluations(String mode, Instant since) {
        synchronized (predictionEvaluations) {
            return predictionEvaluations.stream()
                .filter(e -> mode == null || mode.equals(e.getMode()))
                .filter(e -> since == null || (e.getEvaluatedAt() != null && !e.getEvaluatedAt().isBefore(since)))
                .count();
        }
    }

    public void saveSystemSetting(SystemSetting setting) {
        systemSettings.put(setting.getKey(), setting);
        if (isMongoAvailable()) {
            try { mongoTemplate.save(setting); } catch (Exception ignored) {}
        }
    }

    public void deleteSystemSetting(String key) {
        systemSettings.remove(key);
        if (isMongoAvailable()) {
            try { mongoTemplate.remove(Query.query(Criteria.where("key").is(key)), SystemSetting.class); } catch (Exception ignored) {}
        }
    }

    public List<SystemSetting> findAllSystemSettings() {
        return new ArrayList<>(systemSettings.values());
    }

    public void saveTrainLiveSnapshot(TrainLiveSnapshot snap) {
        trainLiveSnapshots.add(0, snap);
        if (trainLiveSnapshots.size() > 1000) trainLiveSnapshots.remove(trainLiveSnapshots.size() - 1);
        if (isMongoAvailable()) {
            try { mongoTemplate.save(snap); } catch (Exception ignored) {}
        }
    }

    public List<TrainLiveSnapshot> findTrainLiveSnapshots(String trainNumber, int limit) {
        synchronized (trainLiveSnapshots) {
            return trainLiveSnapshots.stream()
                .filter(s -> trainNumber == null || trainNumber.equals(s.getTrainNumber()))
                .sorted((a, b) -> {
                    if (a.getObservedAt() == null && b.getObservedAt() == null) return 0;
                    if (a.getObservedAt() == null) return 1;
                    if (b.getObservedAt() == null) return -1;
                    return b.getObservedAt().compareTo(a.getObservedAt());
                })
                .limit(limit)
                .collect(Collectors.toList());
        }
    }

    public List<AuditLog> getAuditLogs() {
        return new ArrayList<>(auditLogs);
    }

    public List<GateEvent> getGateEvents() {
        return new ArrayList<>(gateEvents);
    }

    public List<Alert> getAlerts() {
        return new ArrayList<>(alerts);
    }

    public List<HistoricalTrainObservation> getHistoricalObservations() {
        return new ArrayList<>(historicalObservations);
    }

    public List<PredictionEvaluation> getPredictionEvaluations() {
        return new ArrayList<>(predictionEvaluations);
    }

    public List<Prediction> getPredictions() {
        return new ArrayList<>(predictions);
    }

    public Map<String, Object> getDbStatus() {
        Map<String, Object> map = new LinkedHashMap<>();
        boolean mongo = isMongoAvailable();
        map.put("state", mongo ? "connected" : "in-memory");
        map.put("allowInMemory", true);
        map.put("inMemoryFallbackActive", !mongo);
        map.put("mongodbConnected", mongo);
        return map;
    }
}
