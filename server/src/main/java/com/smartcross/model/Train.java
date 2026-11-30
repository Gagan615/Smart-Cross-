package com.smartcross.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Document(collection = "trains")
public class Train {
    @Id
    public String id;

    @Indexed(unique = true)
    public String trainNumber;
    public String trainName = "";
    public Map<String, String> sourceStation;
    public Map<String, String> destinationStation;
    public List<String> runningDays;
    public String direction = "UNKNOWN";
    public boolean isMonitored = true;

    public Point currentLocation;
    public Double chainageMeters;
    public Double speedKmh;
    public Double delayMinutes;
    public Instant delayObservedAt;
    public String currentStation = "";
    public String liveStatus = "";
    public Instant lastObservedAt;
    public Instant lastPolledAt;
    public String lastPollError;

    public Train() {}

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getTrainNumber() { return trainNumber; }
    public void setTrainNumber(String trainNumber) { this.trainNumber = trainNumber; }

    public String getTrainName() { return trainName; }
    public void setTrainName(String trainName) { this.trainName = trainName; }

    public Map<String, String> getSourceStation() { return sourceStation; }
    public void setSourceStation(Map<String, String> sourceStation) { this.sourceStation = sourceStation; }

    public Map<String, String> getDestinationStation() { return destinationStation; }
    public void setDestinationStation(Map<String, String> destinationStation) { this.destinationStation = destinationStation; }

    public List<String> getRunningDays() { return runningDays; }
    public void setRunningDays(List<String> runningDays) { this.runningDays = runningDays; }

    public String getDirection() { return direction; }
    public void setDirection(String direction) { this.direction = direction; }

    public boolean isMonitored() { return isMonitored; }
    public void setMonitored(boolean monitored) { isMonitored = monitored; }
    public void setIsMonitored(boolean monitored) { isMonitored = monitored; }

    public Point getCurrentLocation() { return currentLocation; }
    public void setCurrentLocation(Point currentLocation) { this.currentLocation = currentLocation; }

    public Double getChainageMeters() { return chainageMeters; }
    public void setChainageMeters(Double chainageMeters) { this.chainageMeters = chainageMeters; }

    public Double getSpeedKmh() { return speedKmh; }
    public void setSpeedKmh(Double speedKmh) { this.speedKmh = speedKmh; }

    public Double getDelayMinutes() { return delayMinutes; }
    public void setDelayMinutes(Double delayMinutes) { this.delayMinutes = delayMinutes; }

    public Instant getDelayObservedAt() { return delayObservedAt; }
    public void setDelayObservedAt(Instant delayObservedAt) { this.delayObservedAt = delayObservedAt; }

    public String getCurrentStation() { return currentStation; }
    public void setCurrentStation(String currentStation) { this.currentStation = currentStation; }

    public String getLiveStatus() { return liveStatus; }
    public void setLiveStatus(String liveStatus) { this.liveStatus = liveStatus; }

    public Instant getLastObservedAt() { return lastObservedAt; }
    public void setLastObservedAt(Instant lastObservedAt) { this.lastObservedAt = lastObservedAt; }

    public Instant getLastPolledAt() { return lastPolledAt; }
    public void setLastPolledAt(Instant lastPolledAt) { this.lastPolledAt = lastPolledAt; }

    public String getLastPollError() { return lastPollError; }
    public void setLastPollError(String lastPollError) { this.lastPollError = lastPollError; }
}
