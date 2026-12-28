package lab;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Read-only catalog snapshot shared by directory browsing and full-text search. */
@Service
public class CatalogReader {
    public record Lab(long id, String code, String name, String location, String description) { }
    public record Device(long id, String code, long lab_id, String name, String description) { }
    public record Course(long id, String code, String name, String description, List<Long> lab_ids) { }
    public record Material(long id, long lab_id, String type, String title, String content) { }
    public record Catalog(List<Lab> labs, List<Device> devices, List<Course> courses,
                          List<Material> materials) { }
    public record Hit(long id, Long lab_id, String type, String title, String snippet) { }

    private final JdbcTemplate db;
    private volatile Catalog cache;

    public CatalogReader(JdbcTemplate db) {
        this.db = db;
    }

    public Catalog catalog() {
        Catalog value = cache;
        if (value == null) {
            synchronized (this) {
                value = cache;
                if (value == null) {
                    value = load();
                    cache = value;
                }
            }
        }
        return value;
    }

    public List<Hit> search(String q, String type) {
        return SearchIndex.of(catalog()).find(q, type);
    }

    /**
     * A material edit must not expose uncommitted rows. When a transaction is active, keep the
     * old snapshot until commit; a rollback therefore leaves the previous index untouched.
     */
    public void invalidateAfterCommit() {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    invalidate();
                }
            });
        } else {
            invalidate();
        }
    }

    public void invalidate() {
        cache = null;
    }

    private Catalog load() {
        List<Lab> labs = db.query(
                "SELECT id,code,name,location,description FROM lab ORDER BY id",
                (rs, row) -> new Lab(rs.getLong("id"), rs.getString("code"),
                        rs.getString("name"), rs.getString("location"), rs.getString("description")));
        List<Device> devices = db.query(
                "SELECT id,code,lab_id,name,description FROM device ORDER BY id",
                (rs, row) -> new Device(rs.getLong("id"), rs.getString("code"),
                        rs.getLong("lab_id"), rs.getString("name"), rs.getString("description")));

        Map<Long, List<Long>> labsByCourse = new HashMap<>();
        List<long[]> links = db.query(
                "SELECT course_id,lab_id FROM lab_course ORDER BY course_id,lab_id",
                (rs, row) -> new long[]{rs.getLong("course_id"), rs.getLong("lab_id")});
        for (long[] link : links) {
            labsByCourse.computeIfAbsent(link[0], key -> new ArrayList<>()).add(link[1]);
        }
        List<Course> courses = db.query(
                "SELECT id,code,name,description FROM course ORDER BY id",
                (rs, row) -> new Course(rs.getLong("id"), rs.getString("code"),
                        rs.getString("name"), rs.getString("description"), List.of()))
                .stream()
                .map(course -> new Course(course.id(), course.code(), course.name(),
                        course.description(), List.copyOf(labsByCourse.getOrDefault(
                                course.id(), List.of()))))
                .toList();
        List<Material> materials = db.query(
                "SELECT id,lab_id,type,title,content FROM material ORDER BY id",
                (rs, row) -> new Material(rs.getLong("id"), rs.getLong("lab_id"),
                        rs.getString("type"), rs.getString("title"), rs.getString("content")));
        return new Catalog(List.copyOf(labs), List.copyOf(devices), List.copyOf(courses),
                List.copyOf(materials));
    }
}
