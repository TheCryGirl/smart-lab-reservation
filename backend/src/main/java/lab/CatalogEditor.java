package lab;

import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
@Transactional
public class CatalogEditor {
    private final JdbcTemplate db;
    private final CatalogReader reader;

    public CatalogEditor(JdbcTemplate db, CatalogReader reader) {
        this.db = db;
        this.reader = reader;
    }

    static String required(String value, String field, int length) {
        String result = value == null ? "" : value.strip();
        if (result.isEmpty() || result.length() > length) {
            throw new Problem(400, field + "不能为空且不能超过 " + length + " 个字符");
        }
        return result;
    }

    static String code(String value) {
        String result = required(value, "编号", 32);
        if (!result.matches("[A-Za-z0-9_-]+")) {
            throw new Problem(400, "编号仅支持字母、数字、横线和下划线");
        }
        return result.toUpperCase(Locale.ROOT);
    }

    static String description(String value) {
        String result = value == null ? "" : value.strip();
        if (result.length() > 1000) {
            throw new Problem(400, "资源说明不能超过 1000 个字符");
        }
        return result;
    }

    private void checkRoom(Long id) {
        if (id == null || id <= 0
                || db.queryForList("SELECT id FROM lab WHERE id=? FOR UPDATE", Long.class, id).isEmpty()) {
            throw new Problem(400, "请选择有效的实验室");
        }
    }

    private long insert(String sql, Object... values) {
        var key = new GeneratedKeyHolder();
        db.update(connection -> {
            var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < values.length; i++) {
                statement.setObject(i + 1, values[i]);
            }
            return statement;
        }, key);
        return key.getKey().longValue();
    }

    private long persist(Long id, String insertSql, String updateSql, Object... values) {
        try {
            if (id == null || id == 0) {
                return insert(insertSql, values);
            }
            var args = new ArrayList<>(List.of(values));
            args.add(id);
            if (db.update(updateSql, args.toArray()) == 0) {
                throw new Problem(404, "资源不存在，请刷新目录");
            }
            return id;
        } catch (DuplicateKeyException duplicate) {
            throw new Problem(409, "资源编号或同类资料标题已存在");
        }
    }

    private long published(long actor, long id, String kind, boolean created) {
        db.update("INSERT INTO audit_log(actor_id,action,target_id,detail) VALUES (?,?,?,?)",
                actor, "CATALOG_" + kind, id, created ? "新增发布" : "编辑发布");
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                reader.invalidate();
            }
        });
        return id;
    }

    public long lab(long actor, Catalog.Lab data) {
        long id = persist(data.id(),
                "INSERT INTO lab(code,name,location,description) VALUES (?,?,?,?)",
                "UPDATE lab SET code=?,name=?,location=?,description=? WHERE id=?",
                code(data.code()), required(data.name(), "名称", 100),
                required(data.location(), "地点", 120), description(data.description()));
        return published(actor, id, "LAB", isNew(data.id()));
    }

    private static boolean isNew(Long id) {
        return id == null || id == 0;
    }

    public long device(long actor, Catalog.Device data) {
        if (isNew(data.id())) {
            checkRoom(data.lab_id());
        } else {
            // 目录编辑频率低，按统一顺序锁定房间，防止转移时另一个请求写入旧房间的占用。
            var rooms = db.queryForList("SELECT id FROM lab ORDER BY id FOR UPDATE", Long.class);
            if (!rooms.contains(data.lab_id())) {
                throw new Problem(400, "请选择有效的实验室");
            }
            var old = db.queryForList("SELECT lab_id FROM device WHERE id=? FOR UPDATE", Long.class, data.id());
            if (old.isEmpty()) {
                throw new Problem(404, "设备不存在");
            }
            if (!old.get(0).equals(data.lab_id()) && referenced(data.id())) {
                throw new Problem(409, "已有预约、排课或开放设置引用该设备，不能变更所属房间");
            }
        }
        long id = persist(data.id(),
                "INSERT INTO device(code,lab_id,name,description) VALUES (?,?,?,?)",
                "UPDATE device SET code=?,lab_id=?,name=?,description=? WHERE id=?",
                code(data.code()), data.lab_id(), required(data.name(), "设备名称", 100),
                description(data.description()));
        return published(actor, id, "DEVICE", isNew(data.id()));
    }

    private boolean referenced(long device) {
        return Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM booking WHERE device_id=?)
                    OR EXISTS(SELECT 1 FROM availability WHERE device_id=?)
                    OR EXISTS(SELECT 1 FROM schedule WHERE FIND_IN_SET(?,device_ids)>0)
                """, Boolean.class, device, device, Long.toString(device)));
    }

    public long course(long actor, Catalog.Course data) {
        List<Long> selected = data.lab_ids();
        if (selected == null || selected.isEmpty() || selected.stream().anyMatch(r -> r == null || r <= 0)
                || selected.stream().distinct().count() != selected.size()) {
            throw new Problem(400, "请至少关联一间实验室，且不能重复");
        }
        var rooms = db.queryForList("SELECT id FROM lab ORDER BY id FOR UPDATE", Long.class);
        if (!rooms.containsAll(selected)) {
            throw new Problem(400, "课程引用的实验室不存在");
        }
        if (!isNew(data.id())) {
            var used = db.queryForList("SELECT DISTINCT lab_id FROM schedule WHERE course_id=?",
                    Long.class, data.id());
            if (!selected.containsAll(used)) {
                throw new Problem(409, "已有排课使用该实验室，请保留课程关联");
            }
        }
        long id = persist(data.id(),
                "INSERT INTO course(code,name,description) VALUES (?,?,?)",
                "UPDATE course SET code=?,name=?,description=? WHERE id=?",
                code(data.code()), required(data.name(), "课程名称", 100), description(data.description()));
        db.update("DELETE FROM lab_course WHERE course_id=?", id);
        for (long room : selected) {
            db.update("INSERT INTO lab_course(lab_id,course_id) VALUES (?,?)", room, id);
        }
        return published(actor, id, "COURSE", isNew(data.id()));
    }

    public long material(long actor, Catalog.Material data) {
        checkRoom(data.lab_id());
        String type = required(data.type(), "资料类别", 12);
        if (!Set.of("MANUAL", "RULE").contains(type)) {
            throw new Problem(400, "请选择操作手册或管理办法");
        }
        long id = persist(data.id(),
                "INSERT INTO material(lab_id,type,title,content) VALUES (?,?,?,?)",
                "UPDATE material SET lab_id=?,type=?,title=?,content=? WHERE id=?",
                data.lab_id(), type, required(data.title(), "资料标题", 120),
                required(data.content(), "资料正文", 16000));
        return published(actor, id, "MATERIAL", isNew(data.id()));
    }
}
