package com.smartcross.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.Map;

@Document(collection = "phataks")
public class Phatak {
    @Id
    private String id;

    @Indexed(unique = true)
    private int number;
    private String name;
    private Map<String, String> dmsCoordinates;
    private Point location;
    private String group;
    private String stationCorridor = "PTA-DBN";
    private double chainageMeters;
    private double distanceFromTrackMeters;
    private Point nearestRoutePoint;

    private String currentStatus = "UNKNOWN";
    private String statusMode = "LIVE";
    private String statusReason = "";
    private String activeTrainNumber;
    private Instant statusUpdatedAt = Instant.now();

    public Phatak() {}

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public int getNumber() { return number; }
    public void setNumber(int number) { this.number = number; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public Map<String, String> getDmsCoordinates() { return dmsCoordinates; }
    public void setDmsCoordinates(Map<String, String> dmsCoordinates) { this.dmsCoordinates = dmsCoordinates; }

    public Point getLocation() { return location; }
    public void setLocation(Point location) { this.location = location; }

    public String getGroup() { return group; }
    public void setGroup(String group) { this.group = group; }

    public String getStationCorridor() { return stationCorridor; }
    public void setStationCorridor(String stationCorridor) { this.stationCorridor = stationCorridor; }

    public double getChainageMeters() { return chainageMeters; }
    public void setChainageMeters(double chainageMeters) { this.chainageMeters = chainageMeters; }

    public double getDistanceFromTrackMeters() { return distanceFromTrackMeters; }
    public void setDistanceFromTrackMeters(double distanceFromTrackMeters) { this.distanceFromTrackMeters = distanceFromTrackMeters; }

    public Point getNearestRoutePoint() { return nearestRoutePoint; }
    public void setNearestRoutePoint(Point nearestRoutePoint) { this.nearestRoutePoint = nearestRoutePoint; }

    public String getCurrentStatus() { return currentStatus; }
    public void setCurrentStatus(String currentStatus) { this.currentStatus = currentStatus; }

    public String getStatusMode() { return statusMode; }
    public void setStatusMode(String statusMode) { this.statusMode = statusMode; }

    public String getStatusReason() { return statusReason; }
    public void setStatusReason(String statusReason) { this.statusReason = statusReason; }

    public String getActiveTrainNumber() { return activeTrainNumber; }
    public void setActiveTrainNumber(String activeTrainNumber) { this.activeTrainNumber = activeTrainNumber; }

    public Instant getStatusUpdatedAt() { return statusUpdatedAt; }
    public void setStatusUpdatedAt(Instant statusUpdatedAt) { this.statusUpdatedAt = statusUpdatedAt; }
}
