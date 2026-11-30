package com.smartcross.util;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

public final class TimeUtil {
    private TimeUtil() {}

    public static final long IST_OFFSET_MS = 330L * 60 * 1000;
    public static final ZoneId IST_ZONE = ZoneId.of("Asia/Kolkata");
    public static final ZoneId ZONE_IST = IST_ZONE;
    public static final List<String> DAY_NAMES = List.of("SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT");

    public static String istDateString(Instant instant) {
        if (instant == null) instant = Instant.now();
        Instant shifted = instant.plusMillis(IST_OFFSET_MS);
        return shifted.toString().substring(0, 10);
    }

    public static String istDayName(Instant instant) {
        if (instant == null) instant = Instant.now();
        ZonedDateTime zdt = instant.atZone(IST_ZONE);
        return zdt.getDayOfWeek().name().substring(0, 3);
    }

    public static Instant istTimeOnDate(String serviceDate, String hhmm, int dayOffset) {
        if (hhmm == null || !hhmm.matches("^\\d{2}:\\d{2}$")) return null;
        try {
            int h = Integer.parseInt(hhmm.substring(0, 2));
            int m = Integer.parseInt(hhmm.substring(3, 5));
            long base = Instant.parse(serviceDate + "T00:00:00.000Z").toEpochMilli() - IST_OFFSET_MS;
            long millis = base + ((dayOffset * 24L + h) * 60L + m) * 60000L;
            return Instant.ofEpochMilli(millis);
        } catch (Exception e) {
            return null;
        }
    }

    public static String addDays(String serviceDate, int n) {
        LocalDate date = LocalDate.parse(serviceDate);
        return date.plusDays(n).format(DateTimeFormatter.ISO_LOCAL_DATE);
    }
}
