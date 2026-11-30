package com.smartcross.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.UUID;

@Document(collection = "auditlogs")
@CompoundIndex(name = "category_created_idx", def = "{'category': 1, 'createdAt': -1}")
public class AuditLog {
    @Id
    @JsonProperty("_id")
    public String id = UUID.randomUUID().toString();

    public String category;
    public String action;
    public String endpoint;
    public String trainNumber;
    public Integer httpStatus;
    public Boolean success = true;
    public String errorCode;
    public Long latencyMs;
    public String actor = "SYSTEM";
    public Object details;
    public Instant createdAt = Instant.now();

    public AuditLog() {}

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }

    public String getEndpoint() { return endpoint; }
    public void setEndpoint(String endpoint) { this.endpoint = endpoint; }

    public String getTrainNumber() { return trainNumber; }
    public void setTrainNumber(String trainNumber) { this.trainNumber = trainNumber; }

    public Integer getHttpStatus() { return httpStatus; }
    public void setHttpStatus(Integer httpStatus) { this.httpStatus = httpStatus; }

    public Boolean getSuccess() { return success; }
    public void setSuccess(Boolean success) { this.success = success; }

    public String getErrorCode() { return errorCode; }
    public void setErrorCode(String errorCode) { this.errorCode = errorCode; }

    public Long getLatencyMs() { return latencyMs; }
    public void setLatencyMs(Long latencyMs) { this.latencyMs = latencyMs; }

    public String getActor() { return actor; }
    public void setActor(String actor) { this.actor = actor; }

    public Object getDetails() { return details; }
    public void setDetails(Object details) { this.details = details; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
