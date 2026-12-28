package lab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;

class ReportsTest {
    private final LocalDate day = LocalDate.of(2026, 10, 12);
    private final Utilization.Resource room = new Utilization.Resource(1, 0, "A301");
    private final Utilization.Resource device = new Utilization.Resource(1, 1, "D01");
    private final JdbcTemplate db = mock(JdbcTemplate.class);
    private final Reports reports = new Reports(db);

    @Test
    void overlappingExclusionsAndBookingsAreCountedOnlyOnce() {
        Utilization data = new Utilization(day);
        data.schedule(1, day, 1, 2);
        data.configure(1, 1, day, 2, false);
        data.configure(1, 1, day, 3, false);
        data.reserve(1, 1, day, 4, 5);
        data.reserve(1, 1, day, 5, 5);
        data.reserve(1, 0, day, 6, 6);
        Utilization.Table table = data.aggregate(List.of(room, device), day, day, true, 1, 0);
        assertEquals(new Utilization.Row(1, 1, "D01", 7, 2, 1, new BigDecimal("42.86")), table.devices().get(0));
        assertEquals(new Utilization.Row(1, 0, "A301", 8, 1, 0, new BigDecimal("12.50")), table.rooms().get(0));
        assertEquals(table.devices().get(0).rate(), table.trend().get(0).rate());
    }

    @Test
    void aClosedRoomAlsoClosesItsDevicesWhileZeroUseRemainsMeasurable() {
        Utilization data = new Utilization(day);
        for (int slot = 1; slot <= 10; ++slot) {
            data.configure(1, 0, day, slot, false);
        }
        Utilization.Table table = data.aggregate(List.of(room, device), day, day.plusDays(1), false, 1, 0);
        assertNull(table.trend().get(0).rate());
        assertEquals(new BigDecimal("0.00"), table.trend().get(1).rate());
        assertEquals(10, table.devices().get(0).available());
        LocalDate outside = day.plusDays(28);
        assertNull(data.aggregate(List.of(room), outside, outside, false, 1, 0).rooms().get(0).rate());
    }

    @Test
    void trendsUseTheSumOfAvailablePeriodsAndSkipDisabledDeviceLocks() {
        Utilization data = new Utilization(day);
        data.reserve(1, 0, day, 1, 2);
        for (int i = 1; i <= 5; i++) {
            data.configure(1, 1, day, i, false);
        }
        Utilization.Resource extra = new Utilization.Resource(1, 2, "D02");
        Utilization.Table table = data.aggregate(List.of(room, device, extra), day, day, true, 1, 0);
        assertEquals(0, table.devices().get(0).locked());
        assertEquals(2, table.devices().get(1).locked());
        assertEquals(15, table.trend().get(0).available());
        assertEquals(new BigDecimal("13.33"), table.trend().get(0).rate());
    }

    @Test
    void invalidDatesPaginationAndUnknownStatusAreRejectedBeforeDb() {
        assertThrows(Problem.class, () -> new Reports.Filter(day, day.minusDays(1), 0, 0, ""));
        assertThrows(Problem.class, () -> new Reports.Filter(day, day, -2, 0, ""));
        assertThrows(Problem.class, () -> reports.stats(new Reports.Filter(day, day.plusDays(366), 0, 0, "")));
        Reports.Filter f = new Reports.Filter(null, null, 0, 0, "");
        assertThrows(Problem.class, () -> reports.bookings(f, "", 0, 10, false));
        assertThrows(Problem.class, () -> reports.bookings(f, "", 1, 201, false));
        assertThrows(Problem.class, () -> reports.bookings(f, "UNKNOWN", 1, 20, false));
        verifyNoInteractions(db);
    }

    @Test
    void detailsUseOnePredicateForCountAndPageAndRetainCancellation() {
        when(db.queryForObject(contains("COUNT(*)"), eq(Long.class), any(Object[].class))).thenReturn(15L);
        List<Map<String, Object>> expected = List.of(Map.of("id", 19L, "status", "CANCELLED"));
        when(db.queryForList(contains("LIMIT ? OFFSET ?"), any(Object[].class))).thenReturn(expected);
        Auth auth = mock(Auth.class);
        ReportApi api = new ReportApi(auth, reports);
        Reports.Page result = api.bookings(day, day, 1, 3, "", "CANCELLED", 2, 10, true);
        verify(auth).admin();
        verify(db).queryForList(contains("d.device_id IS NULL"), any(LocalDate.class), any(LocalDate.class),
                any(Integer.class), eq(day), eq(day),
                eq(1L), eq(3L), eq(3L), eq("CANCELLED"), eq(10), eq(10L));
        assertEquals(15, result.total());
        assertEquals(expected, result.items());
    }

    @Test
    void statisticsCombineTheThreeBoundedReads() throws Exception {
        LocalDate now = LocalDate.now(ZoneOffset.ofHours(8));
        ResultSet resource = mock(ResultSet.class);
        when(resource.getLong(1)).thenReturn(1L);
        when(resource.getLong(2)).thenReturn(1L);
        when(resource.getString(3)).thenReturn("D01");
        when(db.query(anyString(), ArgumentMatchers.<RowMapper<Utilization.Resource>>any(), any(Object[].class)))
                .thenAnswer(a -> List.of(a.<RowMapper<Utilization.Resource>>getArgument(1).mapRow(resource, 0)));
        doAnswer(a -> {
            RowCallbackHandler callback = a.getArgument(1);
            String query = a.getArgument(0);
            ResultSet rs = mock(ResultSet.class);
            when(rs.getLong(1)).thenReturn(1L);
            when(rs.getLong(2)).thenReturn(1L);
            when(rs.getObject(2, LocalDate.class)).thenReturn(now);
            when(rs.getObject(3, LocalDate.class)).thenReturn(now);
            if (query.contains("schedule")) {
                when(rs.getInt(3)).thenReturn(1);
                when(rs.getInt(4)).thenReturn(2);
            } else if (query.contains("availability")) {
                when(rs.getInt(4)).thenReturn(3);
                when(rs.getBoolean(5)).thenReturn(false);
            } else {
                when(rs.getInt(4)).thenReturn(4);
                when(rs.getInt(5)).thenReturn(6);
            }
            callback.processRow(rs);
            return null;
        }).when(db).query(anyString(), any(RowCallbackHandler.class), any(Object[].class));
        Auth auth = mock(Auth.class);
        Utilization.Table table = new ReportApi(auth, reports).stats(now, now, 1, 1, "DEVICE");
        verify(auth).admin();
        assertEquals(new BigDecimal("42.86"), table.trend().get(0).rate());
    }
}
