package lab;

import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;

@RestController
@RequestMapping("/api/admin")
public class ImportApi {
    private final Auth auth;
    private final ImportService service;

    public ImportApi(Auth auth,ImportService service) {this.auth=auth;this.service=service;}
    record Batch(String batch_id) {}

    @GetMapping("/template")
    ResponseEntity<byte[]> template() {
        auth.admin();
        return ResponseEntity.ok().header("Content-Disposition","attachment; filename=lab-schedule.xlsx")
            .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
            .body(service.template());
    }

    @PostMapping("/preview")
    Object preview(@RequestParam MultipartFile file) throws Exception {return service.preview(auth.admin().id(),file);}

    @PostMapping("/import")
    Object confirm(@RequestBody Batch body) throws Exception {return service.confirm(auth.admin().id(),body.batch_id());}
}

