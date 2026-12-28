package lab;

import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class CatalogApi {
    private final Auth auth;
    private final CatalogReader reader;
    private final CatalogEditor editor;

    public CatalogApi(Auth auth, CatalogReader reader, CatalogEditor editor) {
        this.auth = auth;
        this.reader = reader;
        this.editor = editor;
    }

    @GetMapping("/catalog")
    public Catalog catalog() {
        auth.current();
        return reader.catalog();
    }

    @GetMapping("/search")
    public List<SearchIndex.Hit> search(@RequestParam(defaultValue = "") String q,
                                        @RequestParam(defaultValue = "") String type) {
        auth.current();
        return reader.search(q, type);
    }

    @PostMapping("/admin/labs")
    public Map<String, Long> lab(@RequestBody Catalog.Lab data) {
        return Map.of("id", editor.lab(auth.admin().id(), data));
    }

    @PostMapping("/admin/devices")
    public Map<String, Long> device(@RequestBody Catalog.Device data) {
        return Map.of("id", editor.device(auth.admin().id(), data));
    }

    @PostMapping("/admin/courses")
    public Map<String, Long> course(@RequestBody Catalog.Course data) {
        return Map.of("id", editor.course(auth.admin().id(), data));
    }

    @PostMapping("/admin/materials")
    public Map<String, Long> material(@RequestBody Catalog.Material data) {
        return Map.of("id", editor.material(auth.admin().id(), data));
    }
}
