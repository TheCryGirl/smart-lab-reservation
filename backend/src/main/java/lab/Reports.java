package lab;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** One repeatable-read snapshot per report, including both page and count. */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class Reports {
    private static final ZoneOffset ZONE = ZoneOffset.ofHours(8);
    private final JdbcTemplate db;

    public Reports(JdbcTemplate db) {
        this.db = db;
    }

    public record Filter(LocalDate from, LocalDate to, long labId, long deviceId, String scope) {
        public Filter {
            if (from != null && to != null && from.isAfter(to)) {
                throw new Problem(400, "结束日期不能早于开始日期");
            }
            if (labId < 0 || deviceId < 0 || !Set.of("", "ROOM", "DEVICE").contains(scope)) {
                throw new Problem(400, "请选择正确的资源范围");
            }
        }
    }

    public record Page(List<Map<String, Object>> items, long total) {}

    public Page bookings(Filter f, String status, int page, int size, boolean includeLocked) {
        if (!Set.of("", "ACTIVE", "ENDED", "CANCELLED").contains(status)) {
            throw new Problem(400, "预约状态无效");
        }
        if (page < 1 || size < 1 || size > 200) {
            throw new Problem(400, "请从第 1 页开始，每页最多 200 条");
        }
        LocalDateTime now = LocalDateTime.now(ZONE);
        int finished = 0;
        while (finished < 10 && !Slots.finish(finished + 1).isAfter(now.toLocalTime())) {
            ++finished;
        }
        StringBuilder where = new StringBuilder("""
                FROM (SELECT b.id, b.user_id, b.lab_id, b.device_id, b.day,
                       b.start_slot, b.end_slot, b.version, b.created_at, b.updated_at,
                       CASE WHEN b.status = 'ACTIVE' AND (b.day < ? OR (b.day = ? AND b.end_slot <= ?))
                           THEN 'ENDED' ELSE b.status END AS status, a.username, a.name
                      FROM booking b JOIN account a ON a.id = b.user_id) d
                WHERE 1=1
                """);
        List<Object> args = new ArrayList<>(List.of(now.toLocalDate(), now.toLocalDate(), finished));
        if (f.from() != null) {
            where.append(" AND d.day >= ?");
            args.add(f.from());
        }
        if (f.to() != null) {
            where.append(" AND d.day <= ?");
            args.add(f.to());
        }
        if (f.labId() != 0) {
            where.append(" AND d.lab_id = ?");
            args.add(f.labId());
        }
        if (f.deviceId() != 0) {
            where.append(" AND (d.device_id = ?");
            args.add(f.deviceId());
            if (includeLocked) {
                where.append(" OR (d.device_id IS NULL AND d.lab_id = (SELECT lab_id FROM device WHERE id = ?))");
                args.add(f.deviceId());
            }
            where.append(")");
        } else if ("ROOM".equals(f.scope())) {
            where.append(" AND d.device_id IS NULL");
        } else if ("DEVICE".equals(f.scope())) {
            where.append(" AND d.device_id IS NOT NULL");
        }
        if (!status.isBlank()) {
            where.append(" AND d.status = ?");
            args.add(status);
        }
        Long total = db.queryForObject("SELECT COUNT(*) " + where, Long.class, args.toArray());
        args.add(size);
        args.add((page - 1L) * size);
        List<Map<String, Object>> items = db.queryForList(
                "SELECT d.* " + where + " ORDER BY d.day DESC, d.start_slot DESC, d.id DESC LIMIT ? OFFSET ?",
                args.toArray());
        return new Page(items, total);
    }

    public Utilization.Table stats(Filter f) {
        LocalDate today = LocalDate.now(ZONE);
        LocalDate from = f.from() != null ? f.from() : f.to() == null ? today : f.to().minusDays(6);
        LocalDate to = f.to() != null ? f.to() : from.plusDays(6);
        if (to.isAfter(from.plusDays(365))) {
            throw new Problem(400, "单次统计最多 366 天");
        }
        List<Utilization.Resource> resources = db.query("""
                SELECT lab_id, device_id, label FROM (
                    SELECT id AS lab_id, 0 AS device_id, CONCAT(code, ' ', name) AS label FROM lab
                    UNION ALL
                    SELECT lab_id, id, CONCAT(code, ' ', name) FROM device
                ) r WHERE (? = 0 OR lab_id = ?) AND (? = 0 OR device_id = ?)
                ORDER BY lab_id, device_id
                """, (rs, n) -> new Utilization.Resource(rs.getLong(1), rs.getLong(2), rs.getString(3)),
                f.labId(), f.labId(), f.deviceId(), f.deviceId());
        Utilization data = new Utilization(today);
        db.query("""
                SELECT lab_id, device_id, day, slot, is_open FROM availability
                WHERE day BETWEEN ? AND ? AND (? = 0 OR lab_id = ?)
                """, (RowCallbackHandler) rs -> data.configure(rs.getLong(1), rs.getLong(2),
                rs.getObject(3, LocalDate.class), rs.getInt(4), rs.getBoolean(5)), from, to, f.labId(), f.labId());
        db.query("""
                SELECT lab_id, day, start_slot, end_slot FROM schedule
                WHERE day BETWEEN ? AND ? AND (? = 0 OR lab_id = ?)
                """, (RowCallbackHandler) rs -> data.schedule(rs.getLong(1), rs.getObject(2, LocalDate.class),
                rs.getInt(3), rs.getInt(4)), from, to, f.labId(), f.labId());
        db.query("""
                SELECT lab_id, COALESCE(device_id, 0), day, start_slot, end_slot FROM booking
                WHERE status = 'ACTIVE' AND day BETWEEN ? AND ? AND (? = 0 OR lab_id = ?)
                """, (RowCallbackHandler) rs -> data.reserve(rs.getLong(1), rs.getLong(2),
                rs.getObject(3, LocalDate.class), rs.getInt(4), rs.getInt(5)), from, to, f.labId(), f.labId());
        boolean deviceTrend = f.deviceId() != 0 || "DEVICE".equals(f.scope());
        return data.aggregate(resources, from, to, deviceTrend, f.labId(), f.deviceId());
    }
}
