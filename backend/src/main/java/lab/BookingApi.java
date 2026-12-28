package lab;

import java.time.LocalDate;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import lab.CalendarService.Span;
import lab.BookingService.Change;

@RestController
@RequestMapping("/api")
public class BookingApi {
    private final Auth auth;
    private final BookingService service;
    private final CalendarService calendar;
    public BookingApi(Auth auth,BookingService service,CalendarService calendar) {
        this.auth=auth;
        this.service=service;
        this.calendar=calendar;
    }

    @GetMapping("/week")
    Object week(@RequestParam long lab_id, @RequestParam(defaultValue="0") long device_id,@RequestParam LocalDate start) {
        auth.current();
        return calendar.week(lab_id,device_id,start);
    }
    @GetMapping("/bookings")
    Object own() {return service.own(auth.member().id());}

    @PostMapping("/bookings")
    Object create(@RequestBody Span body) {return Map.of("id",service.create(auth.member(),body));}

    @PostMapping("/bookings/{id}/move")
    Object move(@PathVariable long id,@RequestBody Change body) {
        return Map.of("id",service.revise(auth.member(),id,body,false));
    }

    @PostMapping("/bookings/{id}/cancel")
    Object cancel(@PathVariable long id,@RequestBody Change body) {
        return Map.of("id",service.revise(auth.member(),id,body,true));
    }

    @PostMapping("/admin/availability")
    Object configure(@RequestBody Span body) {
        calendar.configure(auth.admin().id(),body);
        return Map.of("ok",true);
    }
}

