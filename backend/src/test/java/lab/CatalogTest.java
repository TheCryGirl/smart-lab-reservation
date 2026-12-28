package lab;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CatalogTest {
    private final JdbcTemplate db = mock(JdbcTemplate.class);
    private final CatalogReader reader = new CatalogReader(db, true);
    private final CatalogEditor editor = new CatalogEditor(db, reader);

    private Catalog example() {
        return new Catalog(
                List.of(new Catalog.Lab(1L, "A301", "计算机实验室", "东区", "算法验证"),
                        new Catalog.Lab(2L, "B201", "电子实验室", "南区", "电路分析")),
                List.of(new Catalog.Device(1L, "D01", 1L, "图形工作站", "渲染")),
                List.of(new Catalog.Course(1L, "K01", "数据结构", "图论", List.of(1L, 2L))),
                List.of(new Catalog.Material(1L, 1L, "MANUAL", "操作手册",
                                "前".repeat(100) + "防静电腕带" + "后".repeat(100)),
                        new Catalog.Material(2L, 2L, "RULE", "管理办法", "记得工具清点")));
    }

    @Test
    void findsNamedResourcesAndBodyOnlyKeywords() {
        var index = new SearchIndex(example());
        assertEquals(7, index.find(" ", "").size());
        assertEquals(1, index.find("a301", "lab").get(0).lab_id());
        assertEquals(2, index.find("南区", "LAB").get(0).lab_id());
        assertEquals(1, index.find("算法验证", "LAB").size());
        assertEquals(1, index.find("图形工作站", "DEVICE").get(0).id());
        assertEquals(List.of(1L, 2L), index.find("数据结构", "COURSE").stream()
                .map(SearchIndex.Hit::lab_id).toList());
        var text = index.find("防静电腕带", "MANUAL").get(0).snippet();
        assertTrue(text.startsWith("…"));
        assertTrue(text.endsWith("…"));
        assertTrue(text.contains("防静电腕带"));
        assertEquals("管理办法", index.find("清点", "RULE").get(0).title());
        assertTrue(index.find("清点", "MANUAL").isEmpty());
        assertTrue(index.find("无匹配词", "").isEmpty());
        assertTrue(index.find("%", "").isEmpty());
        assertThrows(Problem.class, () -> index.find("", "UNKNOWN"));
        assertThrows(Problem.class, () -> index.find("a".repeat(121), ""));
    }

    @Test
    void snapshotReusedOnlyUntilCommit() {
        var first = reader.catalog();
        assertSame(first, reader.catalog());
        assertTrue(reader.search("anything", "").isEmpty());
        var lab = example().labs().get(0);
        when(db.update(startsWith("UPDATE lab SET"), eq("A301"), eq("计算机实验室"),
                eq("东区"), eq("算法验证"), eq(1L))).thenReturn(1);
        TransactionSynchronizationManager.initSynchronization();
        try {
            assertEquals(1, editor.lab(202, lab));
            assertSame(first, reader.catalog());
            TransactionSynchronizationManager.getSynchronizations().forEach(s -> s.afterCommit());
            assertNotSame(first, reader.catalog());
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
        verify(db, times(2)).query(contains("FROM lab_course"), any(RowCallbackHandler.class));
        var baseline = new CatalogReader(db, false);
        assertNotSame(baseline.catalog(), baseline.catalog());
    }

    @Test
    void rejectBrokenCatalogReferencesAndInvalidFields() {
        assertEquals("K01", CatalogEditor.code(" k01 "));
        assertEquals("", CatalogEditor.description(null));
        assertThrows(Problem.class, () -> CatalogEditor.code("A 301"));
        assertThrows(Problem.class, () -> CatalogEditor.required(" ", "标题", 5));
        assertThrows(Problem.class, () -> CatalogEditor.description("a".repeat(1001)));
        assertThrows(Problem.class, () -> editor.course(202,
                new Catalog.Course(null, "K01", "课程", "", List.of(1L, 1L))));
        assertThrows(Problem.class, () -> editor.course(202,
                new Catalog.Course(null, "K01", "课程", "", List.of(99L))));
        assertThrows(Problem.class, () -> editor.material(202,
                new Catalog.Material(null, 999L, "MANUAL", "标题", "正文")));
        assertThrows(Problem.class, () -> editor.device(202,
                new Catalog.Device(null, "D01", null, "终端", "")));
    }

    @Test
    void protectScheduleAndBookedDevices() {
        when(db.queryForList("SELECT id FROM lab ORDER BY id FOR UPDATE", Long.class))
                .thenReturn(List.of(1L, 2L));
        when(db.queryForList("SELECT DISTINCT lab_id FROM schedule WHERE course_id=?", Long.class, 1L))
                .thenReturn(List.of(1L));
        var unsupported = new Catalog.Course(1L, "K01", "课程", "", List.of(2L));
        assertEquals(409, assertThrows(Problem.class, () -> editor.course(202, unsupported)).status);
        when(db.queryForList("SELECT lab_id FROM device WHERE id=? FOR UPDATE", Long.class, 1L))
                .thenReturn(List.of(1L));
        when(db.queryForObject(contains("EXISTS"), eq(Boolean.class), eq(1L), eq(1L), eq("1")))
                .thenReturn(true);
        var device = new Catalog.Device(1L, "D01", 2L, "终端", "");
        assertEquals(409, assertThrows(Problem.class, () -> editor.device(202, device)).status);
    }

    @Test
    void duplicateTitleAndInvalidTypeReported() {
        when(db.queryForList("SELECT id FROM lab WHERE id=? FOR UPDATE", Long.class, 1L))
                .thenReturn(List.of(1L));
        var invalid = new Catalog.Material(1L, 1L, "BAD", "标题", "正文");
        assertEquals(400, assertThrows(Problem.class, () -> editor.material(202, invalid)).status);
        when(db.update(startsWith("UPDATE material"), eq(1L), eq("RULE"),
                eq("标题"), eq("正文"), eq(1L))).thenThrow(new DuplicateKeyException("duplicate"));
        var duplicate = new Catalog.Material(1L, 1L, "RULE", "标题", "正文");
        assertEquals(409, assertThrows(Problem.class, () -> editor.material(202, duplicate)).status);
    }
}
