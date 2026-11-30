package com.smartcross.seeds;

import com.smartcross.config.CorridorConfig;
import com.smartcross.model.Phatak;
import com.smartcross.model.Point;
import com.smartcross.model.Train;
import com.smartcross.model.TrainPhatakMapping;
import com.smartcross.model.TrainSchedule;
import com.smartcross.railradar.TrainScheduleService;
import com.smartcross.repository.InMemoryStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Component
@Order(1)
public class DataSeeder implements CommandLineRunner {
    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    private final InMemoryStore inMemoryStore;
    private final TrainScheduleService scheduleService;

    public DataSeeder(InMemoryStore inMemoryStore, TrainScheduleService scheduleService) {
        this.inMemoryStore = inMemoryStore;
        this.scheduleService = scheduleService;
    }

    @Override
    public void run(String... args) {
        log.info("Seeding reference data: crossings and bundled schedules...");

        for (var c : CorridorConfig.CROSSINGS) {
            Phatak p = inMemoryStore.findPhatakByNumber(c.number);
            if (p == null) {
                p = new Phatak();
                p.setNumber(c.number);
                p.setCurrentStatus("UNKNOWN");
            }
            p.setName(c.name);
            p.setGroup(c.group);
            p.setChainageMeters(c.chainage);
            p.setDistanceFromTrackMeters(c.offTrackMeters);
            if (c.coordinates != null && c.coordinates.size() >= 2) {
                p.setLocation(new Point(c.coordinates.get(0), c.coordinates.get(1)));
            }
            if (c.snappedPoint != null && c.snappedPoint.length >= 2) {
                p.setNearestRoutePoint(new Point(c.snappedPoint[0], c.snappedPoint[1]));
            }
            inMemoryStore.savePhatak(p);
        }

        List<TrainSchedule> schedules = scheduleService.allBundled();
        for (TrainSchedule s : schedules) {
            Train t = inMemoryStore.findTrainByNumber(s.getTrainNumber());
            if (t == null) {
                t = new Train();
                t.setTrainNumber(s.getTrainNumber());
                t.setMonitored(true);
            }
            t.setTrainName(s.getTrainName());
            t.setRunningDays(s.getRunningDays());
            t.setDirection(s.getCorridorDirection());
            if (s.getStops() != null && !s.getStops().isEmpty()) {
                t.setSourceStation(Map.of("code", s.getStops().get(0).getStationCode(), "name", s.getStops().get(0).getStationName()));
                t.setDestinationStation(Map.of("code", s.getStops().get(s.getStops().size() - 1).getStationCode(), "name", s.getStops().get(s.getStops().size() - 1).getStationName()));
            }
            inMemoryStore.saveTrain(t);

            if (inMemoryStore.findTrainScheduleByNumber(s.getTrainNumber()) == null) {
                inMemoryStore.saveTrainSchedule(s);
            }

            if (s.getStops() != null && s.getCorridorDirection() != null) {
                boolean hasPta = s.getStops().stream().anyMatch(x -> "PTA".equals(x.getStationCode()));
                boolean hasDbn = s.getStops().stream().anyMatch(x -> "DBN".equals(x.getStationCode()));
                if (hasPta && hasDbn) {
                    var order = CorridorConfig.crossingOrder(s.getCorridorDirection());
                    var ends = CorridorConfig.corridorEnds(s.getCorridorDirection());
                    double entry = ends.entry;
                    for (int i = 0; i < order.size(); i++) {
                        var c = order.get(i);
                        TrainPhatakMapping m = new TrainPhatakMapping();
                        m.setTrainNumber(s.getTrainNumber());
                        m.setPhatakNumber(c.number);
                        m.setDirection(s.getCorridorDirection());
                        m.setSequence(i + 1);
                        m.setCrossingChainageMeters(c.chainage);
                        m.setDistanceFromEntryMeters(Math.round(Math.abs(c.chainage - entry)));
                        m.setCalculatedAt(Instant.now());
                        inMemoryStore.saveTrainPhatakMapping(m);
                    }
                }
            }
        }
        log.info("Reference data ready: {} crossings, {} bundled timetables", CorridorConfig.CROSSINGS.size(), schedules.size());
    }
}
