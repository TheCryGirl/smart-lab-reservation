package lab;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 面向小规模实验室资料的子串检索。结果仅含短片段，完整正文由目录提供。 */
public class SearchIndex {
    public record Hit(long id, long lab_id, String type, String title, String snippet) { }

    private record Entry(long id, long lab, String type, String title, String body, String normalized) {
        Entry(long id, long lab, String type, String title, String body) {
            this(id, lab, type, title, body, (title + " " + body).toLowerCase(Locale.ROOT));
        }
    }

    private static final Set<String> TYPES = Set.of("LAB", "DEVICE", "COURSE", "MANUAL", "RULE");
    private final List<Entry> entries;

    SearchIndex(Catalog catalog) {
        var list = new ArrayList<Entry>();
        for (var lab : catalog.labs()) {
            list.add(new Entry(lab.id(), lab.id(), "LAB", lab.code() + " · " + lab.name(),
                    lab.location() + "　" + lab.description()));
        }
        for (var device : catalog.devices()) {
            list.add(new Entry(device.id(), device.lab_id(), "DEVICE",
                    device.code() + " · " + device.name(), device.description()));
        }
        for (var course : catalog.courses()) {
            for (var room : course.lab_ids()) {
                list.add(new Entry(course.id(), room, "COURSE",
                        course.code() + " · " + course.name(), course.description()));
            }
        }
        for (var doc : catalog.materials()) {
            list.add(new Entry(doc.id(), doc.lab_id(), doc.type(), doc.title(), doc.content()));
        }
        entries = List.copyOf(list);
    }

    List<Hit> find(String query, String type) {
        String kind = type.strip().toUpperCase(Locale.ROOT);
        if (!kind.isEmpty() && !TYPES.contains(kind)) {
            throw new Problem(400, "未知的资源类别");
        }
        String term = query.strip().toLowerCase(Locale.ROOT);
        if (term.length() > 120) {
            throw new Problem(400, "检索词过长，请缩短至 120 个字符以内");
        }
        var hits = new ArrayList<Hit>();
        for (var entry : entries) {
            if (!kind.isEmpty() && !kind.equals(entry.type())) {
                continue;
            }
            int pos = entry.normalized().indexOf(term);
            if (pos >= 0) {
                int index = Math.max(0, pos - entry.title().length() - 1);
                hits.add(new Hit(entry.id(), entry.lab(), entry.type(), entry.title(),
                        excerpt(entry.body(), index, term.length())));
            }
        }
        return hits;
    }

    private static String excerpt(String body, int pos, int length) {
        int start = Math.min(body.length(), Math.max(0, pos - 24));
        int end = Math.min(body.length(), Math.max(start + 80, pos + length + 24));
        if (start > 0 && Character.isHighSurrogate(body.charAt(start - 1))) {
            start--;
        }
        if (end < body.length() && Character.isLowSurrogate(body.charAt(end))) {
            end++;
        }
        return (start > 0 ? "…" : "") + body.substring(start, end) + (end < body.length() ? "…" : "");
    }
}
