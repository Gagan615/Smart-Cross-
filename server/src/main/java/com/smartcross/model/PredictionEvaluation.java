package com.smartcross.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.UUID;

@Document(collection = "predictionevaluations")
@CompoundIndex(name = "eval_unique_idx", def = "{'mode': 1, 'serviceDate': 1, 'trainNumber': 1, 'phatakNumber': 1, 'horizonMinutes': 1}", unique = true)
public class PredictionEvaluation {
    @Id
    @JsonProperty("_id")
    public String id = UUID.randomUUID().toString();

    public String mode;
    public String serviceDate;
    public String trainNumber;
    public int phatakNumber;
    public int horizonMinutes;
    public String source;
    public Instant predictedArrival;
    public Instant observedArrival;
    public double errorSeconds;
    public double absoluteErrorSeconds;
    public Instant evaluatedAt = Instant.now();

    public PredictionEvaluation() {}

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }

    public String getServiceDate() { return serviceDate; }
    public void setServiceDate(String serviceDate) { this.serviceDate = serviceDate; }

    public String getTrainNumber() { return trainNumber; }
    public void setTrainNumber(String trainNumber) { this.trainNumber = trainNumber; }

    public int getPhatakNumber() { return phatakNumber; }
    public void setPhatakNumber(int phatakNumber) { this.phatakNumber = phatakNumber; }

    public int getHorizonMinutes() { return horizonMinutes; }
    public void setHorizonMinutes(int horizonMinutes) { this.horizonMinutes = horizonMinutes; }

    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }

    public Instant getPredictedArrival() { return predictedArrival; }
    public void setPredictedArrival(Instant predictedArrival) { this.predictedArrival = predictedArrival; }

    public Instant getObservedArrival() { return observedArrival; }
    public void setObservedArrival(Instant observedArrival) { this.observedArrival = observedArrival; }

    public double getErrorSeconds() { return errorSeconds; }
    public void setErrorSeconds(double errorSeconds) { this.errorSeconds = errorSeconds; }

    public double getAbsoluteErrorSeconds() { return absoluteErrorSeconds; }
    public void setAbsoluteErrorSeconds(double absoluteErrorSeconds) { this.absoluteErrorSeconds = absoluteErrorSeconds; }

    public Instant getEvaluatedAt() { return evaluatedAt; }
    public void setEvaluatedAt(Instant evaluatedAt) { this.evaluatedAt = evaluatedAt; }
}
