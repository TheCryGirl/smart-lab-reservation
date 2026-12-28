package lab;

import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class InboxApi {
    private final Auth auth;
    private final Events events;

    public InboxApi(Auth auth, Events events) {
        this.auth = auth;
        this.events = events;
    }

    @GetMapping("/bookings/{id}/events")
    public List<Events.Event> history(@PathVariable long id) {
        return events.history(auth.member().id(), id);
    }

    @GetMapping("/messages")
    public List<Events.Message> messages() {
        return events.messages(auth.member().id());
    }

    @PostMapping("/messages/{id}/read")
    public Map<String, Object> read(@PathVariable long id) {
        events.read(auth.member().id(), id);
        return Map.of("id", id, "is_read", true);
    }
}
