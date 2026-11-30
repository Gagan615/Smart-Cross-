package com.smartcross.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

@Document(collection = "trainphatakmappings")
@CompoundIndex(name = "train_phatak_idx", def = "{'trainNumber': 1, 'phatakNumber': 1}", unique = true)
public class TrainPhatakMapping {
    @Id
    private String id;

    private String trainNumber;
    private int phatakNumber;
    private String direction;
    private int sequence;
    private double crossingChainageMeters;
    private double distanceFromEntryMeters;
    private Instant calculatedAt = Instant.now();

    public TrainPhatakMapping() {}

    public TrainPhatakMapping(String trainNumber, int phatakNumber, String direction, int sequence, double crossingChainageMeters, double distanceFromEntryMeters) {
        this.trainNumber = trainNumber;
        this.phatakNumber = phatakNumber;
        this.direction = direction;
        this.sequence = sequence;
        this.crossingChainageMeters = crossingChainageMeters;
        this.distanceFromEntryMeters = distanceFromEntryMeters;
        this.calculatedAt = Instant.now();
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getTrainNumber() { return trainNumber; }
    public void setTrainNumber(String trainNumber) { this.trainNumber = trainNumber; }

    public int getPhatakNumber() { return phatakNumber; }
    public void setPhatakNumber(int phatakNumber) { this.phatakNumber = phatakNumber; }

    public String getDirection() { return direction; }
    public void setDirection(String direction) { this.direction = direction; }

    public int getSequence() { return sequence; }
    public void setSequence(int sequence) { this.sequence = sequence; }

    public double getCrossingChainageMeters() { return crossingChainageMeters; }
    public void setCrossingChainageMeters(double crossingChainageMeters) { this.crossingChainageMeters = crossingChainageMeters; }

    public double getDistanceFromEntryMeters() { return distanceFromEntryMeters; }
    public void setDistanceFromEntryMeters(double distanceFromEntryMeters) { this.distanceFromEntryMeters = distanceFromEntryMeters; }

    public Instant getCalculatedAt() { return calculatedAt; }
    public void setCalculatedAt(Instant calculatedAt) { this.calculatedAt = calculatedAt; }
}
