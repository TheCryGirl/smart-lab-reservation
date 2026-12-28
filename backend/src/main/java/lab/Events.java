package lab;

import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Each committed booking version produces one immutable event and one private inbox item. */
@Service
public class Events {
    private final JdbcTemplate db;

    public Events(JdbcTemplate db) {
        this.db = db;
    }

    public record Event(long id, String kind, String body, LocalDateTime created_at) {}
    public record Message(long id, String kind, String body, LocalDateTime created_at, boolean is_read) {}

    @Transactional
    public void emit(long userId, long bookingId, int version, String kind, String body) {
        // Retrying a version preserves its first body, timestamp and read status.
        db.update("""
                INSERT INTO booking_event(booking_id, version, kind, body)
                VALUES (?, ?, ?, ?) ON DUPLICATE KEY UPDATE id = id
                """, bookingId, version, kind, body);
        // Derive the recipient from the saved booking, never from request parameters.
        int matched = db.update("""
                INSERT INTO inbox(event_id, user_id)
                SELECT e.id, b.user_id
                FROM booking_event e JOIN booking b ON b.id = e.booking_id
                WHERE e.booking_id = ? AND e.version = ? AND b.user_id = ?
                ON DUPLICATE KEY UPDATE id = inbox.id
                """, bookingId, version, userId);
        if (matched == 0 && !Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM inbox i JOIN booking_event e ON e.id = i.event_id
                  WHERE e.booking_id = ? AND e.version = ? AND i.user_id = ?)
                """, Boolean.class, bookingId, version, userId))) {
            throw new Problem(409, "收件人与预约人不一致，操作已撤回");
        }
    }

    public List<Event> history(long userId, long bookingId) {
        List<Event> events = db.query("""
                SELECT e.id, e.kind, e.body, e.created_at
                FROM booking_event e JOIN booking b ON b.id = e.booking_id
                WHERE e.booking_id = ? AND b.user_id = ?
                ORDER BY e.version, e.id
                """, (rs, n) -> new Event(rs.getLong(1), rs.getString(2), rs.getString(3),
                rs.getObject(4, LocalDateTime.class)), bookingId, userId);
        if (events.isEmpty()) {
            throw new Problem(404, "未找到预约记录");
        }
        return events;
    }

    public List<Message> messages(long userId) {
        return db.query("""
                SELECT i.id, e.kind, e.body, e.created_at, i.read_at IS NOT NULL
                FROM inbox i JOIN booking_event e ON e.id = i.event_id
                WHERE i.user_id = ? ORDER BY i.id DESC
                """, (rs, n) -> new Message(rs.getLong(1), rs.getString(2), rs.getString(3),
                rs.getObject(4, LocalDateTime.class), rs.getBoolean(5)), userId);
    }

    public void read(long userId, long messageId) {
        int changed = db.update("""
                UPDATE inbox SET read_at = CURRENT_TIMESTAMP(3)
                WHERE id = ? AND user_id = ? AND read_at IS NULL
                """, messageId, userId);
        if (changed == 0 && !Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM inbox WHERE id = ? AND user_id = ?)",
                Boolean.class, messageId, userId))) {
            throw new Problem(404, "未找到站内信");
        }
    }
}
