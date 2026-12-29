package lab;

import java.time.*;
import java.util.*;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static lab.AllocationSolver.*;
import static lab.AllocationSpace.*;

class AllocationSolverTest {
    private final LocalDate today = LocalDate.of(2031, 3, 11);
    private final LocalDate day = today.plusDays(1);
    private final Catalog catalog = new Catalog(
            List.of(new Catalog.Lab(1L,"A301","甲","",""),new Catalog.Lab(2L,"B201","乙","","")),
            LongStream.rangeClosed(1,6).mapToObj(i -> new Catalog.Device(i,"D0"+i,1L,"设备"+i,"")).toList(),
            List.of(new Catalog.Course(1L,"K01","共用","",List.of(1L,2L)),
                    new Catalog.Course(2L,"K02","专用","",List.of(2L))),List.of());

    private AllocationSpace space(List<CalendarService.Entry> entries, Original old) {
        return new AllocationSpace(catalog,today.atTime(10,0),room -> room==1 ? entries : List.of(),old);
    }
    private List<Option> choices(AllocationSpace s, long device, int a, int b, int n) {
        return s.enumerate(new Need(1,device,0,a,b,n),day,1).options();
    }
    @Test void flexibleDeviceMovesToMakeRoomForExclusiveUse() {
        var s=space(List.of(),null);
        var rows=List.of(choices(s,1,1,4,2),choices(s,0,1,2,2),choices(s,2,3,4,2));
        var both=compare(rows,200000);
        assertTrue(both.exact());
        assertEquals(63,s.pairCount());
        assertEquals(2,both.sequential().accepted());
        assertNull(both.sequential().assigned().get(1));
        assertEquals(9,both.sequential().lost_pairs());
        assertEquals(3,both.optimized().accepted());
        assertEquals(6,both.optimized().periods());
        assertEquals(20,both.optimized().lost_pairs());
        assertEquals(2,both.optimized().delay());
        assertEquals(List.of(3,1,3),both.optimized().assigned().stream().map(Slot::start_slot).toList());
        assertEquals(both,compare(rows,200000));
        var bounded=compare(rows,1);
        assertFalse(bounded.exact());
        assertEquals(1,bounded.nodes());
        assertEquals(bounded.sequential(),bounded.optimized());
    }
    @Test void datesPrioritiesAndCourseDomains() {
        var s=space(List.of(),null);
        var range=choices(s,1,2,10,2);
        assertEquals(9,range.stream().min(PRESERVE).orElseThrow().slot().start_slot());
        assertEquals(2,range.stream().min(SOONEST).orElseThrow().slot().start_slot());
        var across=s.enumerate(new Need(0,0,1,5,6,2),day,1).options();
        var compare=compare(List.of(across,choices(s,0,5,6,2)),200000);
        assertEquals(1,compare.sequential().accepted());
        assertEquals(2,compare.optimized().accepted());
        assertEquals(2L,compare.optimized().assigned().get(0).lab_id());
        assertTrue(s.enumerate(new Need(1,0,2,1,2,1),day,1).options().isEmpty());
        assertThrows(Problem.class,()->s.enumerate(new Need(2,1,0,1,2,1),day,1));
        assertThrows(Problem.class,()->choices(s,0,1,2,3));
        assertThrows(Problem.class,()->AllocationSpace.range(today.plusDays(22),7,today));
        assertDoesNotThrow(()->AllocationSpace.range(today.plusDays(21),7,today));
        assertTrue(s.enumerate(new Need(1,0,0,1,3,1),today,1).options().isEmpty());
    }
    @Test void noOpeningCanCrossCourseOffOrBooking() {
        var entries=List.of(new CalendarService.Entry(day,1,2,0,0,"COURSE","课"),
                new CalendarService.Entry(day,3,3,0,0,"OFF","封闭"),
                new CalendarService.Entry(day,4,4,1,0,"OFF","设备停用"),
                new CalendarService.Entry(day,5,6,1,51,"BOOKED","已有预约"),
                new CalendarService.Entry(day,8,8,0,52,"BOOKED","整室预约"));
        var s=space(entries,null);
        assertEquals(List.of(9),choices(s,1,1,10,2).stream().map(x -> x.slot().start_slot()).toList());
        assertEquals(1,choices(s,2,5,6,2).size());
        assertTrue(choices(s,0,5,6,2).isEmpty());
        var moved=space(entries,new Original(51,1,1,day,5,6,1,"ACTIVE"));
        assertTrue(choices(moved,1,5,6,2).isEmpty());
        assertEquals(1,choices(moved,1,6,7,2).size());
        assertTrue(choices(moved,1,7,8,2).isEmpty());
        assertThrows(Problem.class,()->choices(moved,2,5,6,2));
    }
    @Test void preferMoreServedPeriodsOnlyAfterRequestCount() {
        var s=space(List.of(),null);
        var both=compare(List.of(choices(s,1,2,2,1),choices(s,1,1,3,3)),200000);
        assertEquals(1,both.optimized().accepted());
        assertEquals(3,both.optimized().periods());
        assertNull(both.optimized().assigned().get(0));
    }
}
