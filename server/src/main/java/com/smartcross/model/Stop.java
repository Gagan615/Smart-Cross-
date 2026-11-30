package com.smartcross.model;

public class Stop {
    private String stationCode;
    private String stationName = "";
    private String arrivalTime;
    private String departureTime;
    private int dayOffset = 0;
    private Double distanceKm;
    private boolean isHalt = true;
    private Double lat;
    private Double lng;

    public Stop() {}

    public Stop(String stationCode, String stationName, String arrivalTime, String departureTime, int dayOffset, Double distanceKm, boolean isHalt) {
        this.stationCode = stationCode;
        this.stationName = stationName;
        this.arrivalTime = arrivalTime;
        this.departureTime = departureTime;
        this.dayOffset = dayOffset;
        this.distanceKm = distanceKm;
        this.isHalt = isHalt;
    }

    public String getStationCode() { return stationCode; }
    public void setStationCode(String stationCode) { this.stationCode = stationCode; }

    public String getStationName() { return stationName; }
    public void setStationName(String stationName) { this.stationName = stationName; }

    public String getArrivalTime() { return arrivalTime; }
    public void setArrivalTime(String arrivalTime) { this.arrivalTime = arrivalTime; }

    public String getDepartureTime() { return departureTime; }
    public void setDepartureTime(String departureTime) { this.departureTime = departureTime; }

    public int getDayOffset() { return dayOffset; }
    public void setDayOffset(int dayOffset) { this.dayOffset = dayOffset; }

    public Double getDistanceKm() { return distanceKm; }
    public void setDistanceKm(Double distanceKm) { this.distanceKm = distanceKm; }

    public boolean isHalt() { return isHalt; }
    public void setHalt(boolean halt) { isHalt = halt; }

    public Double getLat() { return lat; }
    public void setLat(Double lat) { this.lat = lat; }

    public Double getLng() { return lng; }
    public void setLng(Double lng) { this.lng = lng; }
}
