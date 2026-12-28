package lab;

import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import lab.CalendarService.*;
import org.springframework.jdbc.core.JdbcTemplate;

class CalendarTest {
    final LocalDate day=LocalDate.now().plusDays(2);

    @Test void boundariesAndDates() {
        assertTrue(Slots.overlaps(3,4,4,5));
        assertFalse(Slots.overlaps(3,4,5,6));
        assertThrows(Problem.class,()->Slots.validate(day,4,3));
        assertThrows(Problem.class,()->Slots.validate(day,0,1));
        assertThrows(Problem.class,()->Slots.validate(day,9,11));
        assertThrows(Problem.class,()->Slots.validate(null,1,2));
        assertEquals("PAST",CalendarService.decide(List.of(),day.minusDays(4),1,0,0).state());
        assertEquals("CLOSED",CalendarService.decide(List.of(),day.plusDays(40),1,0,0).state());
    }

    @Test void overlapMatrix() {
        var a=List.of(new Entry(day,3,4,1,4,"BOOKED",""));
        var b=List.of(new Entry(day,1,2,0,3,"BOOKED",""));
        assertEquals("BOOKED",CalendarService.decide(a,day,4,0,0).state());
        assertEquals("FREE",CalendarService.decide(a,day,4,2,0).state());
        assertEquals("BOOKED",CalendarService.decide(b,day,1,2,0).state());
        assertEquals("FREE",CalendarService.decide(a,day,4,1,4).state());
        assertEquals("FREE",CalendarService.decide(a,day,5,0,0).state());
        assertEquals("FREE",CalendarService.decide(a,day.plusDays(1),3,0,0).state());
        var c=List.of(new Entry(day,7,8,0,0,"COURSE",""));
        assertEquals("COURSE",CalendarService.decide(c,day,8,1,0).state());
    }

    @Test void suspendedDevicesDoNotBlockWholeRoom() {
        var entries=List.of(new Entry(day,1,1,1,0,"OFF",""),new Entry(day,2,2,0,0,"OFF",""));
        assertEquals("DISABLED",CalendarService.decide(entries,day,1,1,0).state());
        assertEquals("FREE",CalendarService.decide(entries,day,1,0,0).state());
        assertEquals("CLOSED",CalendarService.decide(entries,day,2,1,0).state());
    }

    @Test void denyBeforeWritingAndNotifying() {
        var db=mock(JdbcTemplate.class);
        var calendar=mock(CalendarService.class);
        var events=mock(Events.class);
        var b=new BookingService(db,calendar,events);
        var user=new Auth.User(1,"S001","测试","STUDENT",false,true);
        assertThrows(Problem.class,()->b.create(user,new Span(1,0,day,1,3,null)));
        verifyNoInteractions(db,calendar,events);
    }

    @Test void failingCheckDoesNotEmit() {
        var db=mock(JdbcTemplate.class);
        var calendar=mock(CalendarService.class);
        var events=mock(Events.class);
        var b=new BookingService(db,calendar,events);
        var user=new Auth.User(1,"S001","测试","STUDENT",true,true);
        var span=new Span(1,0,day,1,3,null);
        doThrow(new Problem(409,"冲突")).when(calendar).ensureFree(span,0);
        assertThrows(Problem.class,()->b.create(user,span));
        verifyNoInteractions(db,events);
    }
}

