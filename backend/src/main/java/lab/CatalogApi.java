package lab;

import java.util.List;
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
    private final CatalogReader catalog;
    private final CatalogEditor editor;

    public CatalogApi(Auth auth, CatalogReader catalog, CatalogEditor editor) {
        this.auth = auth;
        this.catalog = catalog;
        this.editor = editor;
    }

    @GetMapping("/catalog")
    public CatalogReader.Catalog catalog() {
        auth.current();
        return catalog.catalog();
    }

    @GetMapping("/search")
    public List<CatalogReader.Hit> search(@RequestParam(required = false) String q,
                                          @RequestParam(required = false) String type) {
        auth.current();
        return catalog.search(q, type);
    }

    @PostMapping("/admin/labs")
    public CatalogReader.Lab lab(@RequestBody CatalogEditor.Lab data) {
        return editor.lab(auth.admin().id(), data);
    }

    @PostMapping("/admin/devices")
    public CatalogReader.Device device(@RequestBody CatalogEditor.Device data) {
        return editor.device(auth.admin().id(), data);
    }

    @PostMapping("/admin/courses")
    public CatalogReader.Course course(@RequestBody CatalogEditor.Course data) {
        return editor.course(auth.admin().id(), data);
    }

    @PostMapping("/admin/materials")
    public CatalogReader.Material material(@RequestBody CatalogEditor.Material data) {
        return editor.material(auth.admin().id(), data);
    }
}
