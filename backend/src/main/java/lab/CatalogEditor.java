package lab;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Validates and persists catalog resources as one transaction. */
@Service
public class CatalogEditor {
    public record Lab(Long id, String code, String name, String location, String description) { }
    public record Device(Long id, String code, Long lab_id, String name, String description) { }
    public record Course(Long id, String code, String name, String description,
                         List<Long> lab_ids) { }
    public record Material(Long id, Long lab_id, String type, String title, String content) { }

    private final JdbcTemplate db;
    private final CatalogReader reader;

    public CatalogEditor(JdbcTemplate db, CatalogReader reader) {
        this.db = db;
        this.reader = reader;
    }

    @Transactional
    public CatalogReader.Lab lab(long actor, Lab data) {
        if (data == null) {
            throw new Problem(400, "请求内容不能为空");
        }
        String code = required(data.code(), "实验室编号", 32);
        String name = required(data.name(), "实验室名称", 100);
        String location = required(data.location(), "实验室地点", 120);
        String description = optional(data.description(), "实验室说明", 1000);
        Long id = key(data.id());
        if (id != null) {
            requireRow("lab", id, "实验室不存在");
        }
        rejectDuplicate("lab", "code", code, id, "实验室编号已存在");

        String action;
        if (id == null) {
            db.update("INSERT INTO lab(code,name,location,description) VALUES (?,?,?,?)",
                    code, name, location, description);
            id = lastId();
            action = "新增";
        } else {
            db.update("UPDATE lab SET code=?,name=?,location=?,description=? WHERE id=?",
                    code, name, location, description, id);
            action = "更新";
        }
        audit(actor, "LAB_SAVE", id, action + "实验室 " + code + " " + name);
        reader.invalidateAfterCommit();
        return new CatalogReader.Lab(id, code, name, location, description);
    }

    @Transactional
    public CatalogReader.Device device(long actor, Device data) {
        if (data == null) {
            throw new Problem(400, "请求内容不能为空");
        }
        String code = required(data.code(), "设备编号", 32);
        long labId = reference(data.lab_id(), "所属实验室");
        String name = required(data.name(), "设备名称", 100);
        String description = optional(data.description(), "设备说明", 1000);
        Long id = key(data.id());
        requireLab(labId, "所属实验室不存在");

        if (id != null) {
            List<Long> previous = db.query("SELECT lab_id FROM device WHERE id=?",
                    (rs, row) -> rs.getLong(1), id);
            if (previous.isEmpty()) {
                throw new Problem(404, "设备不存在");
            }
            if (previous.get(0) != labId && Boolean.TRUE.equals(db.queryForObject(
                    "SELECT EXISTS(SELECT 1 FROM booking WHERE device_id=?)",
                    Boolean.class, id))) {
                throw new Problem(409, "设备已有预约，不能转移所属实验室");
            }
        }
        rejectDuplicate("device", "code", code, id, "设备编号已存在");

        String action;
        if (id == null) {
            db.update("INSERT INTO device(code,lab_id,name,description) VALUES (?,?,?,?)",
                    code, labId, name, description);
            id = lastId();
            action = "新增";
        } else {
            db.update("UPDATE device SET code=?,lab_id=?,name=?,description=? WHERE id=?",
                    code, labId, name, description, id);
            action = "更新";
        }
        audit(actor, "DEVICE_SAVE", id, action + "设备 " + code + " " + name);
        reader.invalidateAfterCommit();
        return new CatalogReader.Device(id, code, labId, name, description);
    }

    @Transactional
    public CatalogReader.Course course(long actor, Course data) {
        if (data == null) {
            throw new Problem(400, "请求内容不能为空");
        }
        String code = required(data.code(), "课程编号", 32);
        String name = required(data.name(), "课程名称", 100);
        String description = optional(data.description(), "课程说明", 1000);
        Long id = key(data.id());
        if (id != null) {
            requireRow("course", id, "课程不存在");
        }
        rejectDuplicate("course", "code", code, id, "课程编号已存在");

        List<Long> labIds = new ArrayList<>();
        if (data.lab_ids() != null) {
            for (Long raw : data.lab_ids()) {
                long labId = reference(raw, "关联实验室");
                if (!labIds.contains(labId)) {
                    labIds.add(labId);
                }
            }
        }
        labIds.sort(Long::compareTo);
        for (long labId : labIds) {
            requireLab(labId, "关联实验室不存在");
        }

        String action;
        if (id == null) {
            db.update("INSERT INTO course(code,name,description) VALUES (?,?,?)",
                    code, name, description);
            id = lastId();
            action = "新增";
        } else {
            db.update("UPDATE course SET code=?,name=?,description=? WHERE id=?",
                    code, name, description, id);
            db.update("DELETE FROM lab_course WHERE course_id=?", id);
            action = "更新";
        }
        for (long labId : labIds) {
            db.update("INSERT INTO lab_course(lab_id,course_id) VALUES (?,?)", labId, id);
        }
        audit(actor, "COURSE_SAVE", id, action + "课程 " + code + " " + name);
        reader.invalidateAfterCommit();
        return new CatalogReader.Course(id, code, name, description, List.copyOf(labIds));
    }

    @Transactional
    public CatalogReader.Material material(long actor, Material data) {
        if (data == null) {
            throw new Problem(400, "请求内容不能为空");
        }
        long labId = reference(data.lab_id(), "所属实验室");
        String type = required(data.type(), "资料类型", 12).toUpperCase(Locale.ROOT);
        if (!"MANUAL".equals(type) && !"RULE".equals(type)) {
            throw new Problem(400, "资料类型须为 MANUAL 或 RULE");
        }
        String title = required(data.title(), "资料标题", 120);
        String content = required(data.content(), "资料正文", 16000);
        Long id = key(data.id());
        requireLab(labId, "所属实验室不存在");
        if (id != null) {
            requireRow("material", id, "资料不存在");
        }
        if (Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM material
                  WHERE lab_id=? AND type=? AND title=? AND id<>?)
                """, Boolean.class, labId, type, title, id == null ? 0L : id))) {
            throw new Problem(409, "同一实验室同类资料标题不能重复");
        }

        String action;
        if (id == null) {
            db.update("INSERT INTO material(lab_id,type,title,content) VALUES (?,?,?,?)",
                    labId, type, title, content);
            id = lastId();
            action = "新增";
        } else {
            db.update("UPDATE material SET lab_id=?,type=?,title=?,content=? WHERE id=?",
                    labId, type, title, content, id);
            action = "更新";
        }
        audit(actor, "MATERIAL_SAVE", id, action + "资料 " + title + " (" + type + ")");
        reader.invalidateAfterCommit();
        return new CatalogReader.Material(id, labId, type, title, content);
    }

    private Long key(Long id) {
        return id == null || id <= 0 ? null : id;
    }

    private long reference(Long id, String field) {
        if (id == null || id <= 0) {
            throw new Problem(400, field + "无效");
        }
        return id;
    }

    private void requireRow(String table, long id, String message) {
        if (!Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM " + table + " WHERE id=?)", Boolean.class, id))) {
            throw new Problem(404, message);
        }
    }

    private void requireLab(long id, String message) {
        if (!Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM lab WHERE id=?)", Boolean.class, id))) {
            throw new Problem(400, message);
        }
    }

    private void rejectDuplicate(String table, String column, String value, Long id, String message) {
        if (Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM " + table + " WHERE " + column + "=? AND id<>?)",
                Boolean.class, value, id == null ? 0L : id))) {
            throw new Problem(409, message);
        }
    }

    private long lastId() {
        return db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private void audit(long actor, String action, long target, String detail) {
        String value = detail.length() > 500 ? detail.substring(0, 500) : detail;
        db.update("INSERT INTO audit_log(actor_id,action,target_id,detail) VALUES (?,?,?,?)",
                actor, action, target, value);
    }

    private static String text(String value) {
        return value == null ? "" : value.strip();
    }

    private static String required(String value, String field, int max) {
        String text = text(value);
        if (text.isEmpty()) {
            throw new Problem(400, field + "不能为空");
        }
        if (text.codePointCount(0, text.length()) > max) {
            throw new Problem(400, field + "不能超过 " + max + " 个字符");
        }
        return text;
    }

    private static String optional(String value, String field, int max) {
        String text = text(value);
        if (text.codePointCount(0, text.length()) > max) {
            throw new Problem(400, field + "不能超过 " + max + " 个字符");
        }
        return text;
    }
}

