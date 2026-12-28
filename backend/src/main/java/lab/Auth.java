package lab;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;

@Component
public class Auth {
    public record User(long id, String username, String name, String role,
                       boolean can_book, boolean enabled) { }

    static final String FIELDS = "SELECT id,username,name,role,can_book,enabled FROM account";
    static final RowMapper<User> USER = (rs, row) -> new User(rs.getLong("id"),
            rs.getString("username"), rs.getString("name"), rs.getString("role"),
            rs.getBoolean("can_book"), rs.getBoolean("enabled"));
    private static final String KEY = "accountId";

    private final JdbcTemplate db;
    private final HttpServletRequest request;

    public Auth(JdbcTemplate db, HttpServletRequest request) {
        this.db = db;
        this.request = request;
    }

    void logout() {
        HttpSession old = request.getSession(false);
        if (old != null) {
            old.invalidate();
        }
    }

    User login(User user) {
        logout();
        request.getSession(true).setAttribute(KEY, user.id());
        return user;
    }

    public User current() {
        HttpSession session = request.getSession(false);
        if (session == null || !(session.getAttribute(KEY) instanceof Long id)) {
            throw new Problem(401, "请先登录");
        }
        // 会话只缓存编号，停用或调整授权后下一次请求立即生效。
        var found = db.query(FIELDS + " WHERE id=?", USER, id);
        if (found.isEmpty() || !found.get(0).enabled()) {
            logout();
            throw new Problem(401, "账号已停用或不存在，请联系管理员");
        }
        return found.get(0);
    }

    public User admin() {
        User user = current();
        if (!"ADMIN".equals(user.role())) {
            throw new Problem(403, "需要管理员权限");
        }
        return user;
    }

    public User member() {
        User user = current();
        if (!"TEACHER".equals(user.role()) && !"STUDENT".equals(user.role())) {
            throw new Problem(403, "仅限师生操作");
        }
        return user;
    }
}
