package lab;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/** 本地教学用名册，仅用于精确匹配，不提供名册查询接口。 */
@Component
public class Roster {
    record Person(String username, String name, String role) { }

    private final Map<String, Person> people = new HashMap<>();

    public Roster() throws IOException {
        var source = new ClassPathResource("roster.csv");
        try (var reader = new BufferedReader(new InputStreamReader(
                source.getInputStream(), StandardCharsets.UTF_8))) {
            if (!"username,name,role".equals(reader.readLine())) {
                throw new IOException("名册表头不正确");
            }
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                String[] parts = line.split(",", -1);
                if (parts.length != 3 || parts[0].isBlank() || parts[1].isBlank()
                        || !("STUDENT".equals(parts[2]) || "TEACHER".equals(parts[2]))) {
                    throw new IOException("名册存在无效行");
                }
                var person = new Person(parts[0], parts[1], parts[2]);
                if (people.putIfAbsent(person.username(), person) != null) {
                    throw new IOException("名册存在重复学工号");
                }
            }
        }
    }

    Person lookup(String username) {
        return people.get(username);
    }

    void check(String username, String name, String role) {
        if (!new Person(username, name, role).equals(lookup(username))) {
            throw new Problem(400, "学工号、姓名与身份不匹配，请核对后重试");
        }
    }
}
