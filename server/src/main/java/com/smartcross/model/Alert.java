package com.smartcross.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Document(collection = "alerts")
@CompoundIndex(name = "mode_created_idx", def = "{'mode': 1, 'createdAt': -1}")
@CompoundIndex(name = "dedupe_created_idx", def = "{'dedupeKey': 1, 'createdAt': -1}")
public class Alert {
    @Id
    @JsonProperty("_id")
    public String id = UUID.randomUUID().toString();

    public String mode;
    public String type;
    public String severity;
    public List<Integer> phatakNumbers = new ArrayList<>();
    public String trainNumber;
    public String status;
    public String title;
    public String message;
    public String dedupeKey;
    public Map<String, Object> meta;
    public Instant createdAt = Instant.now();

    public Alert() {}

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }

    public String getSeverity() { return severity; }
    public void setSeverity(String severity) { this.severity = severity; }

    public List<Integer> getPhatakNumbers() { return phatakNumbers; }
    public void setPhatakNumbers(List<Integer> phatakNumbers) { this.phatakNumbers = phatakNumbers; }

    public String getTrainNumber() { return trainNumber; }
    public void setTrainNumber(String trainNumber) { this.trainNumber = trainNumber; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }

    public String getDedupeKey() { return dedupeKey; }
    public void setDedupeKey(String dedupeKey) { this.dedupeKey = dedupeKey; }

    public Map<String, Object> getMeta() { return meta; }
    public void setMeta(Map<String, Object> meta) { this.meta = meta; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
