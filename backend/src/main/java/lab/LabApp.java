package lab;

import java.util.Map;
import java.util.TimeZone;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootApplication
public class LabApp {
    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
        SpringApplication.run(LabApp.class, args);
    }

    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    public void ready() {org.slf4j.LoggerFactory.getLogger(LabApp.class).info("LAB_READY");}

    @Bean
    @org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="LAB_DEMO",havingValue="true",matchIfMissing=true)
    ApplicationRunner demo(DemoData data, JdbcTemplate db) {
        return args -> {
            data.seed();
            if (db.queryForObject("SELECT count(*) FROM schedule", Integer.class)==0) {
                db.update("""
                    INSERT INTO schedule(lab_id,course_id,device_ids,day,start_slot,end_slot,batch_id,row_no)
                    SELECT id,(SELECT id FROM course WHERE code='K01'),'',CURRENT_DATE + INTERVAL 1 DAY,
                    3,4,'DEMO',id FROM lab WHERE code IN ('A301','B201','C101')
                    """);
            }
        };
    }
}

@RestControllerAdvice
class Errors {
    @ExceptionHandler(Problem.class)
    ResponseEntity<?> fail(Problem e) {
        return ResponseEntity.status(e.status).body(Map.of("message",e.getMessage()));
    }

    @ExceptionHandler({IllegalArgumentException.class, HttpMessageNotReadableException.class,
        MissingServletRequestParameterException.class, MethodArgumentTypeMismatchException.class,
        java.time.DateTimeException.class, MaxUploadSizeExceededException.class})
    ResponseEntity<?> invalid(Exception e) {
        return fail(new Problem(400,"请检查日期、字段类型和文件大小（最大 1 MB）"));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<?> invalidRow(Exception e) {
        return fail(new Problem(409,"记录重复或仍受其他数据引用，请核对后重试"));
    }
}

