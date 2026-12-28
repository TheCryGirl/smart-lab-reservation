package lab;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class IdentityService {
    public record Credentials(String username, String password) { }
    public record Registration(String username, String name, String role, String password) { }
    public record Change(String name, String role, Boolean enabled, Boolean can_book) { }

    private final JdbcTemplate db;
    private final Roster roster;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    private final String dummy = encoder.encode("invalid-user");

    public IdentityService(JdbcTemplate db, Roster roster) {
        this.db = db;
        this.roster = roster;
    }

    static String text(String value) {
        return value == null ? "" : value.strip();
    }

    static boolean validPassword(String value) {
        return value != null && !value.isBlank() && value.codePointCount(0, value.length()) >= 8
                && value.codePointCount(0, value.length()) <= 64
                && value.getBytes(StandardCharsets.UTF_8).length <= 72;
    }

    @Transactional
    public Auth.User register(Registration data) {
        String code = text(data.username());
        String name = text(data.name());
        String role = text(data.role());
        roster.check(code, name, role);
        if (!validPassword(data.password())) {
            throw new Problem(400, "密码需为 8 至 64 个字符，UTF-8 长度不能超过 72 字节");
        }
        try {
            db.update("INSERT INTO account(username,name,role,password_hash) VALUES (?,?,?,?)",
                    code, name, role, encoder.encode(data.password()));
        } catch (DuplicateKeyException duplicate) {
            throw new Problem(409, "该学工号已注册");
        }
        return db.queryForObject(Auth.FIELDS + " WHERE username=?", Auth.USER, code);
    }

    public Auth.User verify(Credentials data) {
        record Login(Auth.User user, String hash) { }
        var rows = db.query("SELECT id,username,name,role,can_book,enabled,password_hash FROM account "
                + "WHERE username=?", (rs, n) -> new Login(Auth.USER.mapRow(rs, n),
                        rs.getString("password_hash")), text(data.username()));
        Login login = rows.isEmpty() ? new Login(null, dummy) : rows.get(0);
        if (!validPassword(data.password()) || !encoder.matches(data.password(), login.hash())
                || login.user() == null || !login.user().enabled()) {
            throw new Problem(401, "账号、密码错误或账号已停用");
        }
        return login.user();
    }

    public List<Auth.User> users() {
        return db.query(Auth.FIELDS + " WHERE role <> 'ADMIN' ORDER BY username", Auth.USER);
    }

    @Transactional
    public Auth.User update(long actor, long id, Change data) {
        var rows = db.query(Auth.FIELDS + " WHERE id=? FOR UPDATE", Auth.USER, id);
        if (rows.isEmpty()) {
            throw new Problem(404, "师生账号不存在");
        }
        var old = rows.get(0);
        if ("ADMIN".equals(old.role())) {
            throw new Problem(403, "只可维护师生账号");
        }
        String name = data.name() == null ? old.name() : text(data.name());
        String role = data.role() == null ? old.role() : text(data.role());
        roster.check(old.username(), name, role);
        boolean enabled = data.enabled() == null ? old.enabled() : data.enabled();
        boolean canBook = data.can_book() == null ? old.can_book() : data.can_book();
        var changed = new Auth.User(id, old.username(), name, role, canBook, enabled);
        if (changed.equals(old)) {
            return old;
        }
        db.update("UPDATE account SET name=?,role=?,enabled=?,can_book=? WHERE id=?",
                name, role, enabled, canBook, id);
        String detail = "姓名更正=" + !old.name().equals(name) + ", 身份=" + old.role() + "→" + role
                + ", 启用=" + old.enabled() + "→" + enabled + ", 预约=" + old.can_book() + "→" + canBook;
        db.update("INSERT INTO audit_log(actor_id,action,target_id,detail) VALUES (?,'USER_UPDATE',?,?)",
                actor, id, detail);
        return changed;
    }
}
