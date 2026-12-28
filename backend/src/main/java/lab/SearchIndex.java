package lab;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** In-memory index over one catalog snapshot. Names, codes, descriptions and material bodies match. */
public final class SearchIndex {
    private static final Set<String> TYPES =
            Set.of("LAB", "DEVICE", "COURSE", "MANUAL", "RULE");
    private static final int SNIPPET_BEFORE = 24;
    private static final int SNIPPET_AFTER = 48;
    private static final int SNIPPET_EMPTY = 80;

    private record Entry(long id, Long labId, String type, String title, String body,
                         String normalized) { }

    private final List<Entry> entries;

    private SearchIndex(List<Entry> entries) {
        this.entries = List.copyOf(entries);
    }

    public static SearchIndex of(CatalogReader.Catalog catalog) {
        List<Entry> entries = new ArrayList<>();
        for (CatalogReader.Lab lab : catalog.labs()) {
            entries.add(entry(lab.id(), lab.id(), "LAB", lab.name(),
                    lab.code() + " " + lab.description()));
        }
        for (CatalogReader.Device device : catalog.devices()) {
            entries.add(entry(device.id(), device.lab_id(), "DEVICE", device.name(),
                    device.code() + " " + device.description()));
        }
        for (CatalogReader.Course course : catalog.courses()) {
            Long labId = course.lab_ids().isEmpty() ? null : course.lab_ids().get(0);
            entries.add(entry(course.id(), labId, "COURSE", course.name(),
                    course.code() + " " + course.description()));
        }
        for (CatalogReader.Material material : catalog.materials()) {
            entries.add(entry(material.id(), material.lab_id(), material.type(),
                    material.title(), material.content()));
        }
        return new SearchIndex(entries);
    }

    public List<CatalogReader.Hit> find(String q, String type) {
        String requested = type == null ? "" : type.strip().toUpperCase(Locale.ROOT);
        if (!requested.isEmpty() && !TYPES.contains(requested)) {
            throw new Problem(400, "检索类型须为 LAB、DEVICE、COURSE、MANUAL 或 RULE");
        }
        String needle = q == null ? "" : q.strip().toLowerCase(Locale.ROOT);
        List<CatalogReader.Hit> hits = new ArrayList<>();
        for (Entry entry : entries) {
            if (!requested.isEmpty() && !requested.equals(entry.type())) {
                continue;
            }
            if (!needle.isEmpty() && !entry.normalized().contains(needle)) {
                continue;
            }
            hits.add(new CatalogReader.Hit(entry.id(), entry.labId(), entry.type(),
                    entry.title(), excerpt(entry.body(), needle)));
        }
        return List.copyOf(hits);
    }

    /**
     * Return a window around the first match. An empty query yields the beginning of the body;
     * a match in the title only still gets a stable body preview.
     */
    public static String excerpt(String text, String needle) {
        String value = text == null ? "" : text;
        if (value.length() <= SNIPPET_EMPTY) {
            return value;
        }
        if (needle == null || needle.isBlank()) {
            return value.substring(0, SNIPPET_EMPTY) + "…";
        }
        int at = value.toLowerCase(Locale.ROOT).indexOf(needle);
        if (at < 0) {
            return value.substring(0, SNIPPET_EMPTY) + "…";
        }
        int start = safeBoundary(value, Math.max(0, at - SNIPPET_BEFORE));
        int end = safeBoundary(value, Math.min(value.length(),
                at + needle.length() + SNIPPET_AFTER));
        return (start > 0 ? "…" : "") + value.substring(start, end)
                + (end < value.length() ? "…" : "");
    }

    private static Entry entry(long id, Long labId, String type, String title, String body) {
        String normalized = (title + "\n" + body).toLowerCase(Locale.ROOT);
        return new Entry(id, labId, type, title, body, normalized);
    }

    private static int safeBoundary(String value, int index) {
        return index > 0 && index < value.length() && Character.isLowSurrogate(value.charAt(index))
                ? index - 1 : index;
    }
}
