package lab;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** One resource, date and period is one unit. Occupancy is distinct from attendance. */
final class Utilization {
    record Resource(long labId, long deviceId, String label) {}
    record Slot(long labId, long deviceId, LocalDate day, int number) {}
    record Row(long lab_id, long device_id, String label, int available,
               int direct, int locked, BigDecimal rate) {}
    record Table(List<Row> rooms, List<Row> devices, List<Row> trend) {}

    private final LocalDate firstOpen;
    private final LocalDate lastOpen;
    private final Set<Slot> classes = new HashSet<>();
    private final Set<Slot> reservations = new HashSet<>();
    private final Map<Slot, Boolean> overrides = new HashMap<>();

    Utilization(LocalDate today) {
        firstOpen = today.minusDays(27);
        lastOpen = today.plusDays(27);
    }

    void configure(long labId, long deviceId, LocalDate day, int slot, boolean open) {
        overrides.put(new Slot(labId, deviceId, day, slot), open);
    }

    void schedule(long labId, LocalDate day, int start, int end) {
        for (int i = start; i <= end; ++i) {
            classes.add(new Slot(labId, 0, day, i));
        }
    }

    void reserve(long labId, long deviceId, LocalDate day, int start, int end) {
        for (int i = start; i <= end; ++i) {
            reservations.add(new Slot(labId, deviceId, day, i));
        }
    }

    private static final class Count {
        private int available;
        private int direct;
        private int locked;

        void add(Count other) {
            available += other.available;
            direct += other.direct;
            locked += other.locked;
        }

        Row row(Resource resource) {
            BigDecimal rate = available == 0 ? null :
                    BigDecimal.valueOf(100L * (direct + locked))
                            .divide(BigDecimal.valueOf(available), 2, RoundingMode.HALF_UP);
            return new Row(resource.labId(), resource.deviceId(), resource.label(),
                    available, direct, locked, rate);
        }
    }

    private Count measure(Resource resource, LocalDate day) {
        Count count = new Count();
        boolean normallyOpen = !day.isBefore(firstOpen) && !day.isAfter(lastOpen);
        for (int n = 1; n <= 10; ++n) {
            Slot room = new Slot(resource.labId(), 0, day, n);
            Slot target = new Slot(resource.labId(), resource.deviceId(), day, n);
            // A class overlapping a closure excludes this period only once.
            if (!overrides.getOrDefault(room, normallyOpen) || classes.contains(room)
                    || !overrides.getOrDefault(target, true)) {
                continue;
            }
            ++count.available;
            if (reservations.contains(target)) {
                ++count.direct;
            } else if (resource.deviceId() != 0 && reservations.contains(room)) {
                ++count.locked;
            }
        }
        return count;
    }

    Table aggregate(List<Resource> resources, LocalDate from, LocalDate to, boolean deviceTrend,
                    long labId, long deviceId) {
        List<Row> rooms = new ArrayList<>();
        List<Row> devices = new ArrayList<>();
        Map<LocalDate, Count> days = new LinkedHashMap<>();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            days.put(day, new Count());
        }
        for (Resource resource : resources) {
            boolean isDevice = resource.deviceId() != 0;
            Count total = new Count();
            days.forEach((day, dayCount) -> {
                Count part = measure(resource, day);
                total.add(part);
                if (deviceTrend == isDevice) {
                    dayCount.add(part);
                }
            });
            (isDevice ? devices : rooms).add(total.row(resource));
        }
        List<Row> trend = new ArrayList<>();
        days.forEach((day, count) -> trend.add(count.row(new Resource(labId, deviceId, day.toString()))));
        return new Table(rooms, devices, trend);
    }
}
