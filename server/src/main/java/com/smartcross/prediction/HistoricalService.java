package com.smartcross.prediction;

import com.smartcross.model.HistoricalTrainObservation;
import com.smartcross.model.Prediction;
import com.smartcross.model.PredictionEvaluation;
import com.smartcross.repository.InMemoryStore;
import com.smartcross.util.TimeUtil;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class HistoricalService {

    public static final int[] HORIZONS_MIN = {15, 10, 5, 2};
    public static final int HISTORY_WINDOW_DAYS = 60;
    public static final long CACHE_MS = 10 * 60000L;

    private static class CacheEntry {
        TrainHistory value;
        long expires;

        CacheEntry(TrainHistory value, long expires) {
            this.value = value;
            this.expires = expires;
        }
    }

    public static class TrainHistory {
        public Map<Integer, FallbackPredictor.HistoricalStat> perCrossing = new HashMap<>();
        public Double avgSpeedKmh;
    }

    private final InMemoryStore store;
    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();

    public HistoricalService(InMemoryStore store) {
        this.store = store;
    }

    public void invalidate(String trainNumber) {
        cache.remove(trainNumber);
    }

    public TrainHistory getTrainHistory(String trainNumber) {
        CacheEntry hit = cache.get(trainNumber);
        if (hit != null && hit.expires > System.currentTimeMillis()) {
            return hit.value;
        }

        TrainHistory value = new TrainHistory();
        Instant since = Instant.now().minusMillis(HISTORY_WINDOW_DAYS * 86400000L);

        List<HistoricalTrainObservation> all = new ArrayList<>();
        for (int p = 19; p <= 24; p++) {
            all.addAll(store.findHistoricalObservations("LIVE", trainNumber, p));
        }

        Map<Integer, List<Double>> offsetsByPhatak = new HashMap<>();
        List<Double> speeds = new ArrayList<>();

        for (HistoricalTrainObservation obs : all) {
            if (obs.getObservedArrival() != null && obs.getObservedArrival().isAfter(since)) {
                if (obs.getOffsetFromScheduledEntrySeconds() != null) {
                    offsetsByPhatak.computeIfAbsent(obs.getPhatakNumber(), k -> new ArrayList<>())
                        .add(obs.getOffsetFromScheduledEntrySeconds());
                }
                if (obs.getSpeedKmh() != null) {
                    speeds.add(obs.getSpeedKmh());
                }
            }
        }

        for (Map.Entry<Integer, List<Double>> entry : offsetsByPhatak.entrySet()) {
            int phatak = entry.getKey();
            List<Double> offsets = entry.getValue();
            if (!offsets.isEmpty()) {
                double sum = 0;
                for (double o : offsets) sum += o;
                double mean = sum / offsets.size();

                double sumSq = 0;
                for (double o : offsets) sumSq += (o - mean) * (o - mean);
                double std = Math.sqrt(sumSq / offsets.size());

                value.perCrossing.put(phatak, new FallbackPredictor.HistoricalStat(Math.round(mean), offsets.size(), Math.round(std)));
            }
        }

        if (!speeds.isEmpty()) {
            double sum = 0;
            for (double s : speeds) sum += s;
            value.avgSpeedKmh = (double) Math.round(sum / speeds.size());
        }

        cache.put(trainNumber, new CacheEntry(value, System.currentTimeMillis() + CACHE_MS));
        return value;
    }

    public static class PassageRecord {
        public String mode;
        public String serviceDate;
        public String trainNumber;
        public int phatakNumber;
        public String direction;
        public Instant observedArrival;
        public Double speedKmh;
        public Double delayMinutes;
        public Instant scheduledEntryTime;
        public Long closureSeconds;
    }

    public void recordPassage(PassageRecord p) {
        try {
            HistoricalTrainObservation obs = new HistoricalTrainObservation();
            obs.setMode(p.mode);
            obs.setServiceDate(p.serviceDate);
            obs.setDayOfWeek(TimeUtil.istDayName(p.observedArrival));
            obs.setTrainNumber(p.trainNumber);
            obs.setPhatakNumber(p.phatakNumber);
            obs.setDirection(p.direction);
            obs.setObservedArrival(p.observedArrival);
            obs.setSpeedKmh(p.speedKmh != null ? (double) Math.round(p.speedKmh) : null);
            obs.setDelayMinutes(p.delayMinutes);
            obs.setScheduledEntryTime(p.scheduledEntryTime);
            obs.setOffsetFromScheduledEntrySeconds(p.scheduledEntryTime != null
                ? (double) Math.round((p.observedArrival.toEpochMilli() - p.scheduledEntryTime.toEpochMilli()) / 1000.0) : null);
            obs.setEstimatedClosureSeconds(p.closureSeconds != null ? p.closureSeconds.doubleValue() : null);

            store.saveHistoricalObservation(obs);
            invalidate(p.trainNumber);
            evaluatePassage(p);
        } catch (Exception ignored) {}
    }

    public void logPrediction(String mode, String serviceDate, String trainNumber, int phatakNumber, int horizonMinutes, String source, String confidence, Instant predictedArrival) {
        try {
            Prediction pred = new Prediction();
            pred.setMode(mode);
            pred.setServiceDate(serviceDate);
            pred.setTrainNumber(trainNumber);
            pred.setPhatakNumber(phatakNumber);
            pred.setHorizonMinutes(horizonMinutes);
            pred.setSource(source);
            pred.setConfidence(confidence);
            pred.setPredictedArrival(predictedArrival);
            pred.setRecordedAt(Instant.now());
            store.savePrediction(pred);
        } catch (Exception ignored) {}
    }

    private void evaluatePassage(PassageRecord p) {
        List<Prediction> logged = store.findPredictions(p.mode, p.serviceDate, p.trainNumber, p.phatakNumber);
        for (Prediction l : logged) {
            if (l.getPredictedArrival() != null && p.observedArrival != null) {
                double err = Math.round((l.getPredictedArrival().toEpochMilli() - p.observedArrival.toEpochMilli()) / 1000.0);
                PredictionEvaluation eval = new PredictionEvaluation();
                eval.setMode(p.mode);
                eval.setServiceDate(p.serviceDate);
                eval.setTrainNumber(p.trainNumber);
                eval.setPhatakNumber(p.phatakNumber);
                eval.setHorizonMinutes(l.getHorizonMinutes());
                eval.setSource(l.getSource());
                eval.setPredictedArrival(l.getPredictedArrival());
                eval.setObservedArrival(p.observedArrival);
                eval.setErrorSeconds(err);
                eval.setAbsoluteErrorSeconds(Math.abs(err));
                eval.setEvaluatedAt(Instant.now());
                store.savePredictionEvaluation(eval);
            }
        }
    }
}
