package lab;

import java.time.*;
import java.util.*;
import lab.AllocationSpace.Need;
import lab.AllocationSpace.Original;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class AllocationService {
    static final int LIMIT = 200_000;
    private final JdbcTemplate db;
    private final CalendarService calendar;
    private final CatalogReader catalog;

    public AllocationService(JdbcTemplate db, CalendarService calendar, CatalogReader catalog) {
        this.db = db;
        this.calendar = calendar;
        this.catalog = catalog;
    }

    public record Query(LocalDate day, int days, Need need, String priority, long moving_id, int version) {}
    public record Choices(List<AllocationSolver.Slot> choices, int feasible, Map<String, Integer> blocked,
                          int pairs_before, LocalDateTime as_of) {}
    public record Batch(LocalDate day, List<Need> requests) {}
    public record Decision(AllocationSolver.Comparison plans, List<Integer> feasible,
                           List<Map<String, Integer>> blocked, int pairs_before, LocalDateTime as_of) {}

    private Original moving(Auth.User user, Query q, LocalDateTime now) {
        if (q.moving_id == 0) return null;
        var rows = db.query("""
                SELECT id, lab_id, COALESCE(device_id,0), day, start_slot, end_slot, version, status
                FROM booking WHERE user_id=? AND id=?
                """, (rs,i) -> new Original(rs.getLong(1), rs.getLong(2), rs.getLong(3),
                rs.getObject(4, LocalDate.class), rs.getInt(5), rs.getInt(6), rs.getInt(7),
                rs.getString(8)), user.id(), q.moving_id);
        if (rows.isEmpty()) throw new Problem(404, "未找到本人的预约");
        Original old = rows.get(0);
        if (old.version() != q.version || !"ACTIVE".equals(old.status())
                || Slots.passed(old.day(), old.first(), now))
            throw new Problem(409, "原预约已变更或开始，请刷新本人记录");
        return old;
    }

    public Choices suggest(Auth.User user, Query q) {
        BookingService.allowed(user);
        LocalDateTime now = LocalDateTime.now();
        AllocationSpace.range(q.day, q.days, now.toLocalDate());
        if (!"PRESERVE".equals(q.priority) && !"EARLIEST".equals(q.priority))
            throw new Problem(400, "请选择推荐策略");
        var original = moving(user, q, now);
        var space = new AllocationSpace(catalog.load(), now,
                id -> calendar.collect(id, q.day, q.day.plusDays(q.days - 1L)), original);
        var pool = space.enumerate(q.need, q.day, q.days);
        var order = "PRESERVE".equals(q.priority) ? AllocationSolver.PRESERVE : AllocationSolver.SOONEST;
        var list = pool.options().stream().sorted(order).limit(5).map(AllocationSolver.Option::slot).toList();
        return new Choices(list, pool.options().size(), pool.blocked(), space.pairCount(), now);
    }

    public Decision compare(Batch batch) {
        LocalDateTime now = LocalDateTime.now();
        AllocationSpace.range(batch.day, 1, now.toLocalDate());
        if (batch.requests == null || batch.requests.size() < 2 || batch.requests.size() > 8)
            throw new Problem(400, "单日调配支持 2 至 8 笔需求");
        var space = new AllocationSpace(catalog.load(), now,
                id -> calendar.collect(id, batch.day, batch.day), null);
        var rows = new ArrayList<List<AllocationSolver.Option>>();
        var blockers = new ArrayList<Map<String, Integer>>();
        int index = 0;
        for (Need need : batch.requests) {
            index++;
            try {
                var pool = space.enumerate(need, batch.day, 1);
                rows.add(pool.options());
                blockers.add(pool.blocked());
            } catch (Problem ex) {
                throw new Problem(ex.status, "需求 " + index + " · " + ex.getMessage());
            }
        }
        return new Decision(AllocationSolver.compare(rows, LIMIT), rows.stream().map(List::size).toList(),
                blockers, space.pairCount(), now);
    }
}
