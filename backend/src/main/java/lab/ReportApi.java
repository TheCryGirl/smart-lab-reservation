package lab;

import java.time.LocalDate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
public class ReportApi {
    private final Auth auth;
    private final Reports reports;

    public ReportApi(Auth auth, Reports reports) {
        this.auth = auth;
        this.reports = reports;
    }

    @GetMapping("/bookings")
    public Reports.Page bookings(
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            @RequestParam(name = "lab_id", defaultValue = "0") long room,
            @RequestParam(name = "device_id", defaultValue = "0") long device,
            @RequestParam(defaultValue = "") String scope,
            @RequestParam(defaultValue = "") String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(name = "include_locked", defaultValue = "false") boolean includeLocked) {
        auth.admin();
        return reports.bookings(new Reports.Filter(from, to, room, device, scope), status, page, size, includeLocked);
    }

    @GetMapping("/stats")
    public Utilization.Table stats(
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            @RequestParam(name = "lab_id", defaultValue = "0") long room,
            @RequestParam(name = "device_id", defaultValue = "0") long device,
            @RequestParam(defaultValue = "") String scope) {
        auth.admin();
        return reports.stats(new Reports.Filter(from, to, room, device, scope));
    }
}
