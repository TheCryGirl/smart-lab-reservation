package lab;

import java.time.LocalDate;
import java.util.*;
import org.springframework.test.annotation.Rollback;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.mock.web.MockMultipartFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;
import lab.CalendarService.Span;
import lab.BookingService.Change;

@SpringBootTest
@EnabledIfEnvironmentVariable(named="LAB_DB_PASSWORD",matches=".+")
@Transactional
@Rollback
class DatabaseTest {
    @Autowired BookingService service;
    @Autowired CalendarService cal;
    @Autowired ImportService importer;
    @Autowired Events events;
    final Auth.User u=new Auth.User(101,"S101","演示","STUDENT",true,true);
    final LocalDate day=LocalDate.now().plusDays(11);

    @Test void allChangesAndRead() {
        int unread=events.messages(u.id()).size();
        long id=service.create(u,new Span(1,1,day,3,4,null));
        assertEquals("BOOKED",cal.week(1,0,day).get(3).state());
        assertEquals("FREE",cal.week(1,2,day).get(3).state());
        service.revise(u,id,new Change(day,4,5,1),false);
        assertEquals("FREE",cal.week(1,1,day).get(2).state());
        service.revise(u,id,new Change(null,0,0,2),true);
        assertEquals("CANCELLED",service.own(u.id()).get(0).get("status"));
        assertEquals(3,events.history(u.id(),id).size());
        assertEquals(unread+3,events.messages(u.id()).size());
        assertEquals("FREE",cal.week(1,1,day).get(3).state());
    }

    @Test void overlapStopsMoveAndLeavesOriginal() {
        long id=service.create(u,new Span(2,7,day,3,4,null));
        service.create(u,new Span(2,0,day,5,6,null));
        assertThrows(Problem.class,()->service.revise(u,id,new Change(day,4,5,1),false));
        assertEquals(1,events.history(u.id(),id).size());
        assertEquals("BOOKED",cal.week(2,7,day).get(2).state());
    }

    @Test void configurationProtectsExistingSlots() {
        cal.configure(202,new Span(3,13,day,5,6,false));
        assertEquals("DISABLED",cal.week(3,13,day).get(4).state());
        cal.configure(202,new Span(3,13,day,5,6,true));
        service.create(u,new Span(3,13,day,5,6,null));
        assertThrows(Problem.class,()->cal.configure(202,new Span(3,0,day,6,7,false)));
    }

    @Test void confirmRechecksNewBooking() throws Exception {
        var file=new MockMultipartFile("file","lab.xlsx","application/octet-stream",importer.template());
        var prev=importer.preview(202,file);
        assertEquals(1,prev.counts().get("OK"));
        service.create(u,new Span(1,2,LocalDate.now().plusDays(3),1,2,null));
        var result=importer.confirm(202,prev.batch_id());
        assertEquals(1,result.counts().get("CONFLICT"));
        assertEquals(result,importer.confirm(202,prev.batch_id()));
    }

    @Test void realWorkbookAndDuplicates() throws Exception {
        var file=new MockMultipartFile("file","lab.xlsx","application/octet-stream",importer.template());
        var prev=importer.preview(202,file);
        assertEquals(1,importer.confirm(202,prev.batch_id()).counts().get("OK"));
        assertEquals(1,importer.preview(202,file).counts().get("DUPLICATE"));
        assertThrows(Problem.class,()->importer.parse(new MockMultipartFile("file",new byte[0])));
        assertThrows(Problem.class,()->importer.parse(new MockMultipartFile("file","bad.xlsx",null,new byte[]{0,1,2})));
    }
    @Autowired CatalogReader reader;
    @Autowired org.springframework.jdbc.core.JdbcTemplate db;

    @Test void optimizedAndUncachedCatalogHaveSameResults() {
        var source=new CatalogReader(db,false);
        reader.invalidate();
        assertEquals(source.catalog(),reader.catalog());
        assertEquals(18,reader.catalog().devices().size());
        assertEquals(source.search("腕带","MANUAL"),reader.search("腕带","MANUAL"));
        assertFalse(reader.search("腕带","MANUAL").isEmpty());
        assertTrue(reader.search("missing-0429","").isEmpty());
    }

    @Test void endedReservationKeepsOccupancyAndCantBeEdited() {
        long id=service.create(u,new Span(2,9,day,1,2,null));
        db.update("UPDATE booking SET day=? WHERE id=?",LocalDate.now().minusDays(1),id);
        var row=service.own(u.id()).stream().filter(x->((Number)x.get("id")).longValue()==id)
                .findFirst().orElseThrow();
        assertEquals("ENDED",row.get("status"));
        assertEquals(false,row.get("editable"));
        assertThrows(Problem.class,()->service.revise(u,id,new Change(null,0,0,1),true));
    }
}