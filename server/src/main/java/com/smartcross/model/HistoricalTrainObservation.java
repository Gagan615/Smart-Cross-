package com.smartcross.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.UUID;

@Document(collection = "historicaltrainobservations")
@CompoundIndex(name = "hist_unique_idx", def = "{'mode': 1, 'serviceDate': 1, 'trainNumber': 1, 'phatakNumber': 1}", unique = true)
@CompoundIndex(name = "hist_lookup_idx", def = "{'mode': 1, 'trainNumber': 1, 'phatakNumber': 1, 'observedArrival': -1}")
public class HistoricalTrainObservation {
    @Id
    @JsonProperty("_id")
    public String id = UUID.randomUUID().toString();

    public String mode;
    public String serviceDate;
    public String dayOfWeek;
    public String trainNumber;
    public int phatakNumber;
    public String direction = "UNKNOWN";
    public Instant observedArrival;
    public Double speedKmh;
    public Double delayMinutes;
    public Instant scheduledEntryTime;
    public Double offsetFromScheduledEntrySeconds;
    public Double estimatedClosureSeconds;
    public Instant createdAt = Instant.now();

    public HistoricalTrainObservation() {}

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }

    public String getServiceDate() { return serviceDate; }
    public void setServiceDate(String serviceDate) { this.serviceDate = serviceDate; }

    public String getDayOfWeek() { return dayOfWeek; }
    public void setDayOfWeek(String dayOfWeek) { this.dayOfWeek = dayOfWeek; }

    public String getTrainNumber() { return trainNumber; }
    public void setTrainNumber(String trainNumber) { this.trainNumber = trainNumber; }

    public int getPhatakNumber() { return phatakNumber; }
    public void setPhatakNumber(int phatakNumber) { this.phatakNumber = phatakNumber; }

    public String getDirection() { return direction; }
    public void setDirection(String direction) { this.direction = direction; }

    public Instant getObservedArrival() { return observedArrival; }
    public void setObservedArrival(Instant observedArrival) { this.observedArrival = observedArrival; }

    public Double getSpeedKmh() { return speedKmh; }
    public void setSpeedKmh(Double speedKmh) { this.speedKmh = speedKmh; }

    public Double getDelayMinutes() { return delayMinutes; }
    public void setDelayMinutes(Double delayMinutes) { this.delayMinutes = delayMinutes; }

    public Instant getScheduledEntryTime() { return scheduledEntryTime; }
    public void setScheduledEntryTime(Instant scheduledEntryTime) { this.scheduledEntryTime = scheduledEntryTime; }

    public Double getOffsetFromScheduledEntrySeconds() { return offsetFromScheduledEntrySeconds; }
    public void setOffsetFromScheduledEntrySeconds(Double offsetFromScheduledEntrySeconds) { this.offsetFromScheduledEntrySeconds = offsetFromScheduledEntrySeconds; }

    public Double getEstimatedClosureSeconds() { return estimatedClosureSeconds; }
    public void setEstimatedClosureSeconds(Double estimatedClosureSeconds) { this.estimatedClosureSeconds = estimatedClosureSeconds; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
