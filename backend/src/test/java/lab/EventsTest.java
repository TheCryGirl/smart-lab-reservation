package lab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class EventsTest {
    private final JdbcTemplate db = mock(JdbcTemplate.class);
    private final Events events = new Events(db);

    @Test
    void committedVersionAddressesItsOwnRecipientAndRetryPreservesReadTime() {
        when(db.update(contains("INSERT INTO inbox"), eq(82L), eq(2), eq(6L)))
                .thenReturn(1, 0);
        when(db.queryForObject(contains("JOIN booking_event"), eq(Boolean.class),
                eq(82L), eq(2), eq(6L))).thenReturn(true);
        events.emit(6, 82, 2, "MOVED", "A301 第3节改到第4节");
        verify(db).update(contains("booking_event"), eq(82L), eq(2), eq("MOVED"), eq("A301 第3节改到第4节"));
        events.emit(6, 82, 2, "MOVED", "A301 第3节改到第4节");
        assertThrows(Problem.class, () -> events.emit(9, 82, 2, "MOVED", "不匹配"));
    }

    @Test
    void readAndRereadAreIdempotentForOwnerOnly() {
        when(db.update(contains("read_at IS NULL"), eq(19L), eq(2L))).thenReturn(1, 0);
        when(db.queryForObject(contains("SELECT EXISTS"), eq(Boolean.class), eq(19L), eq(2L))).thenReturn(true);
        events.read(2, 19);
        events.read(2, 19);
        assertThrows(Problem.class, () -> events.read(3, 19));
    }

    @Test
    void historyRequiresTheOwnerAndReadStateIsBoolean() throws Exception {
        ResultSet rs = mock(ResultSet.class);
        LocalDateTime t = LocalDateTime.of(2026, 10, 12, 15, 0);
        when(rs.getLong(1)).thenReturn(8L);
        when(rs.getString(2)).thenReturn("CREATED");
        when(rs.getString(3)).thenReturn("B201 预约成功");
        when(rs.getObject(4, LocalDateTime.class)).thenReturn(t);
        when(rs.getBoolean(5)).thenReturn(true);
        when(db.query(anyString(), ArgumentMatchers.<RowMapper<Events.Event>>any(), eq(81L), eq(3L)))
                .thenAnswer(a -> List.of(a.<RowMapper<Events.Event>>getArgument(1).mapRow(rs, 0)));
        when(db.query(anyString(), ArgumentMatchers.<RowMapper<Events.Message>>any(), eq(3L)))
                .thenAnswer(a -> List.of(a.<RowMapper<Events.Message>>getArgument(1).mapRow(rs, 0)));
        Auth auth = mock(Auth.class);
        Auth.User member = new Auth.User(3, "S003", "演示学生", "STUDENT", true, true);
        when(auth.member()).thenReturn(member);
        InboxApi api = new InboxApi(auth, events);
        assertEquals(List.of(new Events.Event(8, "CREATED", "B201 预约成功", t)), api.history(81));
        assertEquals(List.of(new Events.Message(8, "CREATED", "B201 预约成功", t, true)), api.messages());
        assertThrows(Problem.class, () -> events.history(2, 81));
        when(db.update(contains("read_at"), any(Object[].class))).thenReturn(1);
        assertEquals(Map.of("id", 8L, "is_read", true), api.read(8));
    }
}
