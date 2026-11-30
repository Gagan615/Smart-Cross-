package com.smartcross.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

@Document(collection = "phatakpredictions")
@CompoundIndex(name = "pred_unique_idx", def = "{'mode': 1, 'trainNumber': 1, 'phatakNumber': 1}", unique = true)
@CompoundIndex(name = "pred_active_idx", def = "{'mode': 1, 'phatakNumber': 1, 'isActive': 1}")
public class PhatakPrediction {
    @Id
    private String id;

    private String mode;
    private String trainNumber;
    private String trainName = "";
    private int phatakNumber;
    private String direction = "UNKNOWN";
    private String source;
    private String confidence;
    private String status = "APPROACHING";
    private Double distanceMeters;
    private Double etaSeconds;
    private Instant predictedArrival;
    private Instant predictedClosureStart;
    private Instant predictedReopen;
    private Long closureDurationSeconds;
    private Double effectiveSpeedKmh;
    private Double dataAgeSeconds;
    private boolean isActive = true;
    private Instant calculatedAt = Instant.now();

    public PhatakPrediction() {}

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }

    public String getTrainNumber() { return trainNumber; }
    public void setTrainNumber(String trainNumber) { this.trainNumber = trainNumber; }

    public String getTrainName() { return trainName; }
    public void setTrainName(String trainName) { this.trainName = trainName; }

    public int getPhatakNumber() { return phatakNumber; }
    public void setPhatakNumber(int phatakNumber) { this.phatakNumber = phatakNumber; }

    public String getDirection() { return direction; }
    public void setDirection(String direction) { this.direction = direction; }

    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }

    public String getConfidence() { return confidence; }
    public void setConfidence(String confidence) { this.confidence = confidence; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public Double getDistanceMeters() { return distanceMeters; }
    public void setDistanceMeters(Double distanceMeters) { this.distanceMeters = distanceMeters; }

    public Double getEtaSeconds() { return etaSeconds; }
    public void setEtaSeconds(Double etaSeconds) { this.etaSeconds = etaSeconds; }

    public Instant getPredictedArrival() { return predictedArrival; }
    public void setPredictedArrival(Instant predictedArrival) { this.predictedArrival = predictedArrival; }

    public Instant getPredictedClosureStart() { return predictedClosureStart; }
    public void setPredictedClosureStart(Instant predictedClosureStart) { this.predictedClosureStart = predictedClosureStart; }

    public Instant getPredictedReopen() { return predictedReopen; }
    public void setPredictedReopen(Instant predictedReopen) { this.predictedReopen = predictedReopen; }

    public Long getClosureDurationSeconds() { return closureDurationSeconds; }
    public void setClosureDurationSeconds(Long closureDurationSeconds) { this.closureDurationSeconds = closureDurationSeconds; }

    public Double getEffectiveSpeedKmh() { return effectiveSpeedKmh; }
    public void setEffectiveSpeedKmh(Double effectiveSpeedKmh) { this.effectiveSpeedKmh = effectiveSpeedKmh; }

    public Double getDataAgeSeconds() { return dataAgeSeconds; }
    public void setDataAgeSeconds(Double dataAgeSeconds) { this.dataAgeSeconds = dataAgeSeconds; }

    public boolean isActive() { return isActive; }
    public void setActive(boolean active) { isActive = active; }

    public Instant getCalculatedAt() { return calculatedAt; }
    public void setCalculatedAt(Instant calculatedAt) { this.calculatedAt = calculatedAt; }
}
