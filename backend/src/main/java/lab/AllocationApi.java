package lab;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class AllocationApi {
    private final Auth auth;
    private final AllocationService allocation;
    public AllocationApi(Auth auth, AllocationService allocation) {
        this.auth = auth;
        this.allocation = allocation;
    }

    @PostMapping("/allocation/suggest")
    AllocationService.Choices suggest(@RequestBody AllocationService.Query query) {
        return allocation.suggest(auth.member(), query);
    }

    @PostMapping("/admin/allocation/compare")
    AllocationService.Decision compare(@RequestBody AllocationService.Batch batch) {
        auth.admin();
        return allocation.compare(batch);
    }
}
