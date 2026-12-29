package lab;
import static org.junit.jupiter.api.Assertions.*;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@EnabledIfEnvironmentVariable(named="LAB_DB_PASSWORD",matches=".+")
class ReviewRollbackTest {
    @Autowired BookingService booking;
    @Autowired PlatformTransactionManager transactions;
    @Autowired CalendarService calendar;
    @Autowired JdbcTemplate db;
    static final class AbortBeforeCommit extends RuntimeException {}
    long count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table,Long.class);
    }
    @Test void beforeCommitFailureLeavesNoNewRows() {
        var account = new Auth.User(102,"S102","演示","STUDENT",true,true);
        var day = LocalDate.now().plusDays(20);
        var span = new CalendarService.Span(2,9,day,1,1,null);
        var tx = new TransactionTemplate(transactions);
        long orders=count("booking"), events=count("booking_event"), mail=count("inbox");
        assertEquals("FREE",calendar.week(2,9,day).get(0).state());
        for(int attempt=0;attempt<2;attempt++){
            assertThrows(AbortBeforeCommit.class, () -> tx.executeWithoutResult(status->{
                booking.create(account,span);
                assertEquals(orders+1,count("booking"));
                assertEquals(events+1,count("booking_event"));
                assertEquals(mail+1,count("inbox"));
                throw new AbortBeforeCommit();
            }));
            assertEquals(orders,count("booking"));
            assertEquals(events,count("booking_event"));
            assertEquals(mail,count("inbox"));
            assertEquals("FREE",calendar.week(2,9,day).get(0).state());
        }
    }
}

