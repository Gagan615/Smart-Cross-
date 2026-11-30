package com.smartcross.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.UUID;

@Document(collection = "trainlivesnapshots")
@CompoundIndex(name = "train_observed_idx", def = "{'trainNumber': 1, 'observedAt': -1}", unique = true)
public class TrainLiveSnapshot {
    @Id
    @JsonProperty("_id")
    public String id = UUID.randomUUID().toString();

    public String trainNumber;
    public Instant observedAt;
    public Instant receivedAt = Instant.now();
    public Point location;
    public Double chainageMeters;
    public String positionMethod = "NONE";
    public Double speedKmh;
    public Double delayMinutes;
    public String currentStation = "";
    public boolean atStation = false;
    public String liveStatus = "";

    public TrainLiveSnapshot() {}

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getTrainNumber() { return trainNumber; }
    public void setTrainNumber(String trainNumber) { this.trainNumber = trainNumber; }

    public Instant getObservedAt() { return observedAt; }
    public void setObservedAt(Instant observedAt) { this.observedAt = observedAt; }

    public Instant getReceivedAt() { return receivedAt; }
    public void setReceivedAt(Instant receivedAt) { this.receivedAt = receivedAt; }

    public Point getLocation() { return location; }
    public void setLocation(Point location) { this.location = location; }

    public Double getChainageMeters() { return chainageMeters; }
    public void setChainageMeters(Double chainageMeters) { this.chainageMeters = chainageMeters; }

    public String getPositionMethod() { return positionMethod; }
    public void setPositionMethod(String positionMethod) { this.positionMethod = positionMethod; }

    public Double getSpeedKmh() { return speedKmh; }
    public void setSpeedKmh(Double speedKmh) { this.speedKmh = speedKmh; }

    public Double getDelayMinutes() { return delayMinutes; }
    public void setDelayMinutes(Double delayMinutes) { this.delayMinutes = delayMinutes; }

    public String getCurrentStation() { return currentStation; }
    public void setCurrentStation(String currentStation) { this.currentStation = currentStation; }

    public boolean isAtStation() { return atStation; }
    public void setAtStation(boolean atStation) { this.atStation = atStation; }

    public String getLiveStatus() { return liveStatus; }
    public void setLiveStatus(String liveStatus) { this.liveStatus = liveStatus; }
}
