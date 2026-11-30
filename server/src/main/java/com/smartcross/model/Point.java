package com.smartcross.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.Arrays;

public class Point {
    private String type = "Point";
    private double[] coordinates;

    public Point() {}

    public Point(double longitude, double latitude) {
        this.coordinates = new double[]{longitude, latitude};
    }

    public Point(double[] coordinates) {
        this.coordinates = coordinates;
    }

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }

    public double[] getCoordinates() { return coordinates; }
    public void setCoordinates(double[] coordinates) { this.coordinates = coordinates; }

    @Override
    public String toString() {
        return "Point{coordinates=" + Arrays.toString(coordinates) + "}";
    }
}
