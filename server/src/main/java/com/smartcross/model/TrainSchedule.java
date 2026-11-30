package com.smartcross.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Document(collection = "trainschedules")
public class TrainSchedule {
    @Id
    public String id;

    @Indexed(unique = true)
    public String trainNumber;
    public String trainName = "";
    public List<String> runningDays = new ArrayList<>();
    public String corridorDirection = "UNKNOWN";
    public List<Stop> stops = new ArrayList<>();
    public String source = "BUNDLED_SEED";
    public Boolean verified = false;
    public Instant fetchedAt = Instant.now();

    public TrainSchedule() {}

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getTrainNumber() { return trainNumber; }
    public void setTrainNumber(String trainNumber) { this.trainNumber = trainNumber; }

    public String getTrainName() { return trainName; }
    public void setTrainName(String trainName) { this.trainName = trainName; }

    public List<String> getRunningDays() { return runningDays; }
    public void setRunningDays(List<String> runningDays) { this.runningDays = runningDays; }

    public String getCorridorDirection() { return corridorDirection; }
    public void setCorridorDirection(String corridorDirection) { this.corridorDirection = corridorDirection; }

    public List<Stop> getStops() { return stops; }
    public void setStops(List<Stop> stops) { this.stops = stops; }

    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }

    public Boolean isVerified() { return verified; }
    public void setVerified(Boolean verified) { this.verified = verified; }

    public Instant getFetchedAt() { return fetchedAt; }
    public void setFetchedAt(Instant fetchedAt) { this.fetchedAt = fetchedAt; }
}
