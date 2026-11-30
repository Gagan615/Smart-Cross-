package com.smartcross.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.UUID;

@Document(collection = "gateevents")
@CompoundIndex(name = "mode_phatak_time_idx", def = "{'mode': 1, 'phatakNumber': 1, 'timestamp': -1}")
public class GateEvent {
    @Id
    @JsonProperty("_id")
    public String id = UUID.randomUUID().toString();

    public String mode;
    public int phatakNumber;
    public String previousStatus;
    public String newStatus;
    public String trainNumber;
    public String source;
    public String confidence;
    public String reason = "";
    public Long previousStateDurationSeconds;
    public Instant timestamp = Instant.now();

    public GateEvent() {}

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }

    public int getPhatakNumber() { return phatakNumber; }
    public void setPhatakNumber(int phatakNumber) { this.phatakNumber = phatakNumber; }

    public String getPreviousStatus() { return previousStatus; }
    public void setPreviousStatus(String previousStatus) { this.previousStatus = previousStatus; }

    public String getNewStatus() { return newStatus; }
    public void setNewStatus(String newStatus) { this.newStatus = newStatus; }

    public String getTrainNumber() { return trainNumber; }
    public void setTrainNumber(String trainNumber) { this.trainNumber = trainNumber; }

    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }

    public String getConfidence() { return confidence; }
    public void setConfidence(String confidence) { this.confidence = confidence; }

    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }

    public Long getPreviousStateDurationSeconds() { return previousStateDurationSeconds; }
    public void setPreviousStateDurationSeconds(Long previousStateDurationSeconds) { this.previousStateDurationSeconds = previousStateDurationSeconds; }

    public Instant getTimestamp() { return timestamp; }
    public void setTimestamp(Instant timestamp) { this.timestamp = timestamp; }
}
