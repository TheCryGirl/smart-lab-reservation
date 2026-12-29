package lab;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.LongFunction;
import lab.AllocationSolver.Option;
import lab.AllocationSolver.Slot;

/** Read-only working set for one request. No participant identities are kept in options. */
final class AllocationSpace {
    record Need(long lab_id, long device_id, long course_id, int first, int last, int length) {}
    record Original(long id, long room, long device, LocalDate day, int first, int last,
                    int version, String status) {}
    record Pool(List<Option> options, Map<String, Integer> blocked) {}
    private record RoomDay(long room, LocalDate day) {}
    private record Pair(long room, long device, LocalDate day, int start) {}
    private record Grid(Map<Long, CalendarService.Cell[]> cells, Map<Long, int[]> pairs) {}

    private final Catalog catalog;
    private final LocalDateTime now;
    private final LongFunction<List<CalendarService.Entry>> reader;
    private final Original original;
    private final Map<Long,List<CalendarService.Entry>> occupancy = new HashMap<>();
    private final Map<RoomDay, Grid> grids = new HashMap<>();
    private final Map<Pair, Integer> ids = new HashMap<>();

    AllocationSpace(Catalog catalog, LocalDateTime now,
                    LongFunction<List<CalendarService.Entry>> reader, Original original) {
        this.catalog = catalog;
        this.now = now;
        this.reader = reader;
        this.original = original;
    }

    static void range(LocalDate day, int days, LocalDate today) {
        if (day == null || days < 1 || days > 7 || day.isBefore(today)
                || day.isAfter(today.plusDays(28L - days)))
            throw new Problem(400, "请在今天起 28 天内选择连续 1 至 7 天");
    }

    private List<Long> rooms(Need n) {
        if (n == null || n.lab_id < 0 || n.device_id < 0 || n.course_id < 0
                || n.first < 1 || n.last > 10 || n.length < 1 || n.length > n.last - n.first + 1)
            throw new Problem(400, "请核对资源、起止节次和连续节数，时段应完全落在第 1 至 10 节内");
        if (original != null && (original.room != n.lab_id || original.device != n.device_id))
            throw new Problem(400, "改期只允许调整原预约的时段");
        if (n.device_id > 0 && catalog.devices().stream()
                .noneMatch(d -> d.id() == n.device_id && d.lab_id() == n.lab_id))
            throw new Problem(400, "指定设备必须属于所选实验室");
        var labs = catalog.labs().stream().map(Catalog.Lab::id)
                .filter(id -> n.lab_id == 0 || id == n.lab_id).sorted().toList();
        if (labs.isEmpty()) throw new Problem(400, "当前没有符合条件的实验室");
        if (n.course_id == 0) return labs;
        var course = catalog.courses().stream().filter(c -> c.id() == n.course_id).findFirst()
                .orElseThrow(() -> new Problem(400, "课程已变更，请重新选择"));
        return labs.stream().filter(course.lab_ids()::contains).toList();
    }

    private Grid grid(RoomDay rd) {
        var entries = occupancy.computeIfAbsent(rd.room, id -> reader.apply(id));
        var targets = new ArrayList<Long>();
        targets.add(0L); // 0 is exclusive use of the entire room
        catalog.devices().stream().filter(d -> d.lab_id() == rd.room)
                .map(Catalog.Device::id).forEach(targets::add);
        var cells = new LinkedHashMap<Long, CalendarService.Cell[]>();
        var pairs = new LinkedHashMap<Long, int[]>();
        for (long target : targets) {
            var row = new CalendarService.Cell[11];
            var pairIds = new int[10];
            Arrays.fill(pairIds, -1);
            for (int s = 1; s <= 10; s++) {
                row[s] = CalendarService.decideAt(entries, rd.day, s, target,
                        original == null ? 0 : original.id, now);
                if (s > 1 && free(row[s - 1]) && free(row[s])) {
                    Pair key = new Pair(rd.room, target, rd.day, s - 1);
                    pairIds[s - 1] = ids.computeIfAbsent(key, k -> ids.size());
                }
            }
            cells.put(target, row);
            pairs.put(target, pairIds);
        }
        return new Grid(cells, pairs);
    }

    private static boolean free(CalendarService.Cell cell) { return "FREE".equals(cell.state()); }

    private static BitSet loss(Grid grid, long device, int first, int last) {
        BitSet lost = new BitSet();
        for (var resource : grid.pairs.entrySet()) {
            if (!Slots.clashes(device, resource.getKey())) continue;
            for (int pair = Math.max(1, first - 1); pair <= Math.min(last, 9); pair++) {
                int id = resource.getValue()[pair];
                if (id >= 0) lost.set(id);
            }
        }
        return lost;
    }

    Pool enumerate(Need n, LocalDate day, int days) {
        var labs = rooms(n);
        var options = new ArrayList<Option>();
        var reasons = new TreeMap<String, Integer>();
        if (labs.isEmpty()) reasons.put("所选范围内无支持该课程的实验室", 1);
        for (long lab : labs) {
            for (int i = 0; i < days; i++) {
                LocalDate date = day.plusDays(i);
                Grid grid = grids.computeIfAbsent(new RoomDay(lab, date), this::grid);
                var row = grid.cells.get(n.device_id);
                for (int first = n.first; first <= n.last - n.length + 1; first++) {
                    int end = first + n.length - 1;
                    String reason = null;
                    if (original != null && date.equals(original.day)
                            && first == original.first && end == original.last)
                        reason = "与原预约相同";
                    for (int k = first; k <= end && reason == null; k++)
                        if (!free(row[k])) reason = row[k].reason();
                    if (reason != null) {
                        reasons.merge(reason, 1, Integer::sum);
                        continue;
                    }
                    BitSet lost = loss(grid, n.device_id, first, end);
                    options.add(new Option(new Slot(lab, n.device_id, date, first, end,
                            lost.cardinality(), i * 10 + first - n.first), lost));
                }
            }
        }
        return new Pool(options, reasons);
    }

    int pairCount() { return ids.size(); }
}
