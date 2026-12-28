package lab;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;
import javax.sql.DataSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class DemoData {
    private final JdbcTemplate db;
    private final DataSource source;
    private final Roster roster;

    public DemoData(JdbcTemplate db, DataSource source, Roster roster) {
        this.db = db;
        this.source = source;
        this.roster = roster;
    }

    /** 仅由入口在演示模式调用。历史数据和学生后来注册的账号均不得重置。 */
    @Transactional
    public void seed() {
        if (db.queryForObject("SELECT COUNT(*) FROM account", Long.class) > 0
                || db.queryForObject("SELECT COUNT(*) FROM lab", Long.class) > 0) {
            return;
        }
        var sql = new ResourceDatabasePopulator(new ClassPathResource("demo.sql"));
        sql.setSqlScriptEncoding(StandardCharsets.UTF_8.name());
        sql.execute(source);
        var rows = new ArrayList<Object[]>();
        var encoder = new BCryptPasswordEncoder();
        for (int id = 1; id <= 201; id++) {
            String code = id == 201 ? "T001" : String.format(Locale.ROOT, "S%03d", id);
            var person = roster.lookup(code);
            rows.add(new Object[]{id, code, person.name(), person.role(), encoder.encode("Demo@12345"), 1});
        }
        rows.add(new Object[]{202, "admin", "实验室管理员", "ADMIN", encoder.encode("Demo@12345"), 0});
        db.batchUpdate("INSERT INTO account(id,username,name,role,password_hash,can_book) "
                + "VALUES (?,?,?,?,?,?)", rows);
    }
}
