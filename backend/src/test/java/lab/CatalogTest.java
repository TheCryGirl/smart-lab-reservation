package lab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class CatalogTest {
    private static final String OLD_BODY =
            "上机前检查工位编号。若需操作训练用元件，请先联系指导教师检查防静电腕带。";
    private static final String NEW_BODY =
            "更新后的正文说明：进入实验室必须佩戴防静电腕带，并在离场前登记。";

    @Test
    void searchFindsBodyOnlyKeywordAndFiltersByType() {
        SearchIndex index = SearchIndex.of(sample(OLD_BODY));

        List<CatalogReader.Hit> hits = index.find(" 防静电腕带 ", null);
        assertEquals(1, hits.size());
        CatalogReader.Hit hit = hits.get(0);
        assertEquals(1L, hit.id());
        assertEquals(1L, hit.lab_id());
        assertEquals("MANUAL", hit.type());
        assertEquals("工作站上机手册", hit.title());
        assertTrue(hit.snippet().contains("防静电腕带"));

        assertTrue(index.find("防静电腕带", "RULE").isEmpty());
        assertTrue(index.find("不存在的关键词", "").isEmpty());
        assertEquals(4, index.find("", "").size());
        assertEquals(1, index.find("a301", "LAB").size());
        assertThrows(Problem.class, () -> index.find("", "UNKNOWN"));
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void cacheRefreshesOnlyAfterCommitAndRollbackLeavesOldIndex() {
        JdbcTemplate db = mock(JdbcTemplate.class);
        AtomicReference<String> body = new AtomicReference<>(OLD_BODY);
        when(db.query(contains("FROM lab ORDER BY id"),
                ArgumentMatchers.<RowMapper<CatalogReader.Lab>>any()))
                .thenReturn(List.of(new CatalogReader.Lab(1, "A301", "计算机实验室",
                        "实验楼 A 座三层东侧", "图形计算")));
        when(db.query(contains("FROM device ORDER BY id"),
                ArgumentMatchers.<RowMapper<CatalogReader.Device>>any()))
                .thenReturn(List.of(new CatalogReader.Device(1, "D01", 1, "图形工作站", "三维建模")));
        when(db.query(contains("FROM lab_course"),
                ArgumentMatchers.<RowMapper<long[]>>any()))
                .thenReturn(List.of(new long[]{1L, 1L}));
        when(db.query(contains("FROM course ORDER BY id"),
                ArgumentMatchers.<RowMapper<CatalogReader.Course>>any()))
                .thenReturn(List.of(new CatalogReader.Course(1, "K01", "数据结构与算法实验",
                        "观察栈、队列和树结构。", List.of())));
        when(db.query(contains("FROM material ORDER BY id"),
                ArgumentMatchers.<RowMapper<CatalogReader.Material>>any()))
                .thenAnswer(call -> List.of(new CatalogReader.Material(1, 1, "MANUAL",
                        "工作站上机手册", body.get())));

        CatalogReader reader = new CatalogReader(db);
        CatalogReader.Catalog first = reader.catalog();
        assertSame(first, reader.catalog());
        assertEquals(OLD_BODY, first.materials().get(0).content());

        body.set(NEW_BODY);
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
        try {
            reader.invalidateAfterCommit();
            assertSame(first, reader.catalog());
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
        // The transaction rolled back: the old snapshot and its search results remain valid.
        assertSame(first, reader.catalog());

        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
        try {
            reader.invalidateAfterCommit();
            for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
                sync.afterCommit();
            }
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
        CatalogReader.Catalog updated = reader.catalog();
        assertNotSame(first, updated);
        assertEquals(NEW_BODY, updated.materials().get(0).content());
        assertEquals(1, SearchIndex.of(updated).find("防静电腕带", null).size());
    }

    @Test
    void materialRejectsUnknownLabAndDuplicateTitle() {
        JdbcTemplate db = mock(JdbcTemplate.class);
        CatalogReader reader = mock(CatalogReader.class);
        CatalogEditor editor = new CatalogEditor(db, reader);

        when(db.queryForObject(contains("FROM lab WHERE id"), eq(Boolean.class), eq(99L)))
                .thenReturn(false);
        Problem missingLab = assertThrows(Problem.class, () -> editor.material(202,
                new CatalogEditor.Material(null, 99L, "MANUAL", "临时资料", "正文")));
        assertEquals(400, missingLab.status);

        when(db.queryForObject(contains("FROM course WHERE code"), eq(Boolean.class),
                eq("K09"), eq(0L))).thenReturn(false);
        Problem missingCourseLab = assertThrows(Problem.class, () -> editor.course(202,
                new CatalogEditor.Course(null, "K09", "临时课程", "", List.of(99L))));
        assertEquals(400, missingCourseLab.status);

        when(db.queryForObject(contains("FROM lab WHERE id"), eq(Boolean.class), eq(1L)))
                .thenReturn(true);
        when(db.queryForObject(contains("FROM material"), eq(Boolean.class),
                eq(1L), eq("MANUAL"), eq("工作站上机手册"), eq(0L))).thenReturn(true);
        Problem duplicate = assertThrows(Problem.class, () -> editor.material(202,
                new CatalogEditor.Material(null, 1L, "MANUAL", "工作站上机手册", "另一段正文")));
        assertEquals(409, duplicate.status);
        verify(db, never()).update(startsWith("INSERT INTO material"),
                any(), any(), any(), any());
    }

    @Test
    void deviceWithExistingBookingCannotChangeLab() {
        JdbcTemplate db = mock(JdbcTemplate.class);
        CatalogEditor editor = new CatalogEditor(db, mock(CatalogReader.class));

        when(db.queryForObject(contains("FROM lab WHERE id"), eq(Boolean.class), eq(2L)))
                .thenReturn(true);
        when(db.query(eq("SELECT lab_id FROM device WHERE id=?"),
                ArgumentMatchers.<RowMapper<Long>>any(), eq(7L)))
                .thenReturn(List.of(1L));
        when(db.queryForObject(contains("FROM booking WHERE device_id"),
                eq(Boolean.class), eq(7L))).thenReturn(true);
        when(db.queryForObject(contains("FROM device WHERE code"),
                eq(Boolean.class), eq("D07"), eq(7L))).thenReturn(false);

        Problem problem = assertThrows(Problem.class, () -> editor.device(202,
                new CatalogEditor.Device(7L, "D07", 2L, "数字示波器", "双通道时域波形观测")));
        assertEquals(409, problem.status);
        assertTrue(problem.getMessage().contains("预约"));
        verify(db, never()).update(startsWith("UPDATE device"),
                any(), any(), any(), any(), any());
    }

    @Test
    void createIsAuditedAndCatalogApiRequiresAdminForWrites() {
        JdbcTemplate db = mock(JdbcTemplate.class);
        CatalogReader reader = mock(CatalogReader.class);
        CatalogEditor editor = new CatalogEditor(db, reader);
        when(db.queryForObject(contains("FROM lab WHERE code"), eq(Boolean.class),
                eq("A401"), eq(0L))).thenReturn(false);
        when(db.queryForObject("SELECT LAST_INSERT_ID()", Long.class)).thenReturn(4L);

        CatalogReader.Lab saved = editor.lab(202,
                new CatalogEditor.Lab(null, " A401 ", "新实验室", "实验楼 A 座四层", "测试场地"));
        assertEquals(4L, saved.id());
        assertEquals("A401", saved.code());
        verify(db).update(startsWith("INSERT INTO lab"),
                eq("A401"), eq("新实验室"), eq("实验楼 A 座四层"), eq("测试场地"));
        verify(db).update(startsWith("INSERT INTO audit_log"),
                eq(202L), eq("LAB_SAVE"), eq(4L), contains("A401"));
        verify(reader).invalidateAfterCommit();

        CatalogReader.Catalog snapshot = sample(OLD_BODY);
        when(reader.catalog()).thenReturn(snapshot);
        when(reader.search("防静电腕带", null)).thenReturn(List.of(
                new CatalogReader.Hit(1, 1L, "MANUAL", "工作站上机手册", "…防静电腕带…")));
        Auth auth = mock(Auth.class);
        Auth.User member = new Auth.User(203, "S201", "林晓禾", "STUDENT", true, true);
        when(auth.current()).thenReturn(member);
        CatalogApi api = new CatalogApi(auth, reader, editor);
        assertEquals(snapshot, api.catalog());
        assertEquals(1, api.search("防静电腕带", null).size());

        when(auth.admin()).thenThrow(new Problem(403, "需要管理员权限"));
        assertEquals(403, assertThrows(Problem.class, () -> api.lab(
                new CatalogEditor.Lab(null, "A402", "第二实验室", "实验楼 A 座四层", ""))).status);
    }

    private static CatalogReader.Catalog sample(String manualBody) {
        return new CatalogReader.Catalog(
                List.of(new CatalogReader.Lab(1, "A301", "计算机实验室",
                        "实验楼 A 座三层东侧", "图形计算与数据分析")),
                List.of(new CatalogReader.Device(1, "D01", 1, "图形工作站", "三维建模")),
                List.of(new CatalogReader.Course(1, "K01", "数据结构与算法实验",
                        "观察栈、队列和树结构。", List.of(1L))),
                List.of(new CatalogReader.Material(1, 1, "MANUAL",
                        "工作站上机手册", manualBody)));
    }
}
