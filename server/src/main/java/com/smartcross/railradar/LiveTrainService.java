package com.smartcross.railradar;

import com.smartcross.config.CorridorConfig;
import com.smartcross.gis.PositionResolver;
import com.smartcross.model.Point;
import com.smartcross.model.Train;
import com.smartcross.model.TrainLiveSnapshot;
import com.smartcross.prediction.FallbackPredictor;
import com.smartcross.repository.InMemoryStore;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.*;

@Service
public class LiveTrainService {

    private final RailRadarClient client;
    private final TrainDataNormalizer normalizer;
    private final PositionResolver positionResolver;
    private final CorridorConfig corridor;
    private final InMemoryStore store;

    public LiveTrainService(RailRadarClient client, TrainDataNormalizer normalizer, PositionResolver positionResolver, CorridorConfig corridor, InMemoryStore store) {
        this.client = client;
        this.normalizer = normalizer;
        this.positionResolver = positionResolver;
        this.corridor = corridor;
        this.store = store;
    }

    public static class LiveTrainResult {
        public boolean ok;
        public String errorCode;
        public Integer status;
        public List<String> issues = new ArrayList<>();
        public FallbackPredictor.Observation observation;
        public TrainDataNormalizer.NormalizedLiveStatus normalized;
        public Double chainage;
        public String positionMethod;
        public double[] coordinates;
        public boolean fromCache;
    }

    public LiveTrainResult fetchLiveTrain(String trainNumber, PositionResolver.KmPosts kmPosts, String purpose, boolean persist) {
        LiveTrainResult result = new LiveTrainResult();
        String n = String.valueOf(trainNumber).trim();
        if (!n.matches("^[0-9A-Za-z\\-_/ ]{1,20}$")) {
            result.ok = false;
            result.errorCode = "INVALID_TRAIN_NUMBER";
            return result;
        }

        RailRadarClient.ApiResponse res = client.get("/v1/trains/" + n + "/live", 20000L, n, purpose != null ? purpose : "LIVE_STATUS");
        if (!res.ok) {
            if (persist) {
                Train t = store.findTrainByNumber(n);
                if (t != null) {
                    t.setLastPolledAt(Instant.now());
                    t.setLastPollError(res.errorCode);
                    store.saveTrain(t);
                }
            }
            result.ok = false;
            result.errorCode = res.errorCode;
            result.status = res.status;
            return result;
        }

        TrainDataNormalizer.NormalizedLiveStatus norm = normalizer.normalizeLiveStatus(res.data, n, Instant.now());
        if (!norm.ok) {
            if (persist) {
                Train t = store.findTrainByNumber(n);
                if (t != null) {
                    t.setLastPolledAt(Instant.now());
                    t.setLastPollError(String.join(",", norm.issues));
                    store.saveTrain(t);
                }
            }
            result.ok = false;
            result.errorCode = "INVALID_PAYLOAD";
            result.issues = norm.issues;
            return result;
        }

        PositionResolver.ObservationInput input = new PositionResolver.ObservationInput();
        input.gps = norm.gps;
        input.route = norm.route;
        input.distanceFromOriginKm = norm.distanceFromOriginKm;
        input.atStation = norm.atStation;
        input.currentStationCode = norm.currentStationCode;

        PositionResolver.ChainageResolution pos = positionResolver.resolveChainage(input, kmPosts);

        result.ok = true;
        result.normalized = norm;
        result.chainage = pos.chainage;
        result.positionMethod = pos.method;
        result.coordinates = pos.chainage != null ? corridor.pointAtChainage(pos.chainage) : null;
        result.issues = new ArrayList<>(norm.issues);
        result.issues.addAll(pos.issues);
        result.fromCache = res.fromCache;

        FallbackPredictor.Observation obs = new FallbackPredictor.Observation();
        obs.chainage = pos.chainage;
        obs.speedKmh = norm.speedKmh;
        obs.observedAt = norm.observedAt;
        obs.delayMinutes = norm.delayMinutes;
        obs.atStation = norm.atStation;
        obs.currentStationCode = norm.currentStationCode;
        obs.positionMethod = pos.method;
        obs.dataSource = "LIVE_API";
        result.observation = obs;

        if (persist && !res.fromCache) {
            persistObservation(n, norm, pos, result.coordinates);
        }

        return result;
    }

    private void persistObservation(String trainNumber, TrainDataNormalizer.NormalizedLiveStatus norm, PositionResolver.ChainageResolution pos, double[] coordinates) {
        try {
            Train t = store.findTrainByNumber(trainNumber);
            if (t == null) {
                t = new Train();
                t.setTrainNumber(trainNumber);
            }
            if (norm.trainName != null && !norm.trainName.isEmpty()) t.setTrainName(norm.trainName);
            if (coordinates != null) t.setCurrentLocation(new Point(coordinates));
            t.setChainageMeters(pos.chainage);
            t.setSpeedKmh(norm.speedKmh);
            t.setDelayMinutes(norm.delayMinutes);
            if (norm.delayMinutes != null) t.setDelayObservedAt(norm.observedAt);
            t.setCurrentStation(norm.currentStationCode);
            t.setLiveStatus(norm.liveStatus);
            t.setLastObservedAt(norm.observedAt);
            t.setLastPolledAt(Instant.now());
            t.setLastPollError(norm.issues.isEmpty() ? null : String.join(",", norm.issues));
            store.saveTrain(t);

            TrainLiveSnapshot snap = new TrainLiveSnapshot();
            snap.setTrainNumber(trainNumber);
            snap.setObservedAt(norm.observedAt);
            snap.setReceivedAt(norm.receivedAt);
            if (coordinates != null) snap.setLocation(new Point(coordinates));
            snap.setChainageMeters(pos.chainage);
            snap.setPositionMethod(pos.method);
            snap.setSpeedKmh(norm.speedKmh);
            snap.setDelayMinutes(norm.delayMinutes);
            snap.setCurrentStation(norm.currentStationCode);
            snap.setAtStation(norm.atStation);
            snap.setLiveStatus(norm.liveStatus);
            store.saveTrainLiveSnapshot(snap);
        } catch (Exception ignored) {}
    }
}
