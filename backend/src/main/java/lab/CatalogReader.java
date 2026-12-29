package lab;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CatalogReader {
    private record Snapshot(Catalog catalog, SearchIndex index) { }

    private final JdbcTemplate db;
    private final boolean optimized;
    private final AtomicReference<Snapshot> cache = new AtomicReference<>(new Snapshot(null, null));

    public CatalogReader(JdbcTemplate db, @Value("${LAB_OPTIMIZED:true}") boolean optimized) {
        this.db = db;
        this.optimized = optimized;
    }

    void invalidate() {
        // 每次创建新的标记对象，防止发布前尚未结束的加载请求将旧数据写回。
        cache.set(new Snapshot(null, null));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Catalog catalog() {
        return snapshot().catalog();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<SearchIndex.Hit> search(String query, String type) {
        return snapshot().index().find(query, type);
    }

    private Snapshot snapshot() {
        Snapshot old = cache.get();
        if (optimized && old.index() != null) {
            return old;
        }
        Catalog catalog = load();
        Snapshot result = new Snapshot(catalog, new SearchIndex(catalog));
        if (optimized) {
            cache.compareAndSet(old, result);
        }
        return result;
    }

    // Allocation needs current lab/course links from the same snapshot as occupancy.
    Catalog load() {
        var labs = db.query("SELECT id,code,name,location,description FROM lab ORDER BY id",
                (rs, n) -> new Catalog.Lab(rs.getLong(1), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getString(5)));
        var devices = db.query("SELECT id,code,lab_id,name,description FROM device ORDER BY id",
                (rs, n) -> new Catalog.Device(rs.getLong(1), rs.getString(2), rs.getLong(3),
                        rs.getString(4), rs.getString(5)));
        var ids = new HashMap<Long, List<Long>>();
        db.query("SELECT course_id,lab_id FROM lab_course ORDER BY course_id,lab_id",
                (RowCallbackHandler) rs -> ids.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>())
                        .add(rs.getLong(2)));
        var courses = db.query("SELECT id,code,name,description FROM course ORDER BY id",
                (rs, n) -> new Catalog.Course(rs.getLong(1), rs.getString(2), rs.getString(3),
                        rs.getString(4), List.copyOf(ids.getOrDefault(rs.getLong(1), List.of()))));
        var materials = db.query("SELECT id,lab_id,type,title,content FROM material ORDER BY id",
                (rs, n) -> new Catalog.Material(rs.getLong(1), rs.getLong(2), rs.getString(3),
                        rs.getString(4), rs.getString(5)));
        return new Catalog(labs, devices, courses, materials);
    }
}
