package lab;

import java.time.*;
import java.util.*;
import lab.CalendarService.Span;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BookingService {
    private final JdbcTemplate db;
    private final CalendarService calendar;
    private final Events events;

    public BookingService(JdbcTemplate db, CalendarService calendar, Events events) {
        this.db=db;
        this.calendar=calendar;
        this.events=events;
    }

    public record Change(LocalDate day,int start_slot,int end_slot,int version) {}
    record Original(long room,long device,LocalDate day,int first,int last,int version,String status) {}

    static String when(LocalDate day,int first,int last) {
        return day+" 第 "+first+"–"+last+" 节";
    }
    static void allowed(Auth.User user) {
        if(!user.can_book()) throw new Problem(403,"预约权限已停用，请联系管理员");
    }

    @Transactional
    public long create(Auth.User user,Span s) {
        allowed(user);
        Slots.validate(s.day(),s.start_slot(),s.end_slot());
        // Serialize the room AND all its devices before inspecting any occupancy.
        String name=calendar.resource(s.lab_id(),s.device_id(),true);
        calendar.ensureFree(s,0);
        db.update("""
            INSERT INTO booking(user_id,lab_id,device_id,day,start_slot,end_slot)
            VALUES (?,?,NULLIF(?,0),?,?,?)
            """,user.id(),s.lab_id(),s.device_id(),s.day(),s.start_slot(),s.end_slot());
        long id=db.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
        events.emit(user.id(),id,1,"CREATED","预约成功 · "+name+" · "+when(s.day(),s.start_slot(),s.end_slot()));
        return id;
    }

    @Transactional
    public long revise(Auth.User user,long id,Change next,boolean cancel) {
        if(!cancel) {
            allowed(user);
            Slots.validate(next.day,next.start_slot,next.end_slot);
        }
        // Same lock order for schedule, cancellation and rescheduling.
        var own=db.queryForList("SELECT lab_id FROM booking WHERE id=? AND user_id=?",Long.class,id,user.id());
        if(own.isEmpty()) throw new Problem(404,"未找到本人的预约");
        calendar.resource(own.get(0),0,true);
        Original old=db.queryForObject("""
                SELECT lab_id,device_id,day,start_slot,end_slot,version,status FROM booking WHERE id=? AND user_id=? FOR UPDATE
                """,(rs,i)->new Original(rs.getLong(1),rs.getLong(2),rs.getDate(3).toLocalDate(),
                         rs.getInt(4),rs.getInt(5),rs.getInt(6),rs.getString(7)),id,user.id());
        if(old.version!=next.version || !"ACTIVE".equals(old.status) || Slots.passed(old.day,old.first))
            throw new Problem(409,"记录已变更或预约已开始，请刷新");
        String before=calendar.resource(old.room,old.device,false)+" · "+when(old.day,old.first,old.last);
        if(cancel) {
            db.update("UPDATE booking SET status='CANCELLED',version=version+1 WHERE id=?",id);
            events.emit(user.id(),id,old.version+1,"CANCELLED","预约已取消 · "+before);
        } else {
            if(old.day.equals(next.day) && old.first==next.start_slot && old.last==next.end_slot)
                throw new Problem(400,"新旧时段相同");
            calendar.ensureFree(new Span(old.room,old.device,next.day,next.start_slot,next.end_slot,null),id);
            db.update("UPDATE booking SET day=?,start_slot=?,end_slot=?,version=version+1 WHERE id=?",
                    next.day,next.start_slot,next.end_slot,id);
            events.emit(user.id(),id,old.version+1,"MOVED","预约已改期 · "+before+" → "+when(next.day,next.start_slot,next.end_slot));
        }
        return id;
    }

    public List<Map<String,Object>> own(long uid) {
        var rows=db.queryForList("SELECT * FROM booking WHERE user_id=? ORDER BY id DESC",uid);
        for(var row:rows) {
            LocalDate day=LocalDate.parse(row.get("day").toString());
            row.put("day",day.toString());
            boolean active="ACTIVE".equals(row.get("status"));
            if(active && !day.atTime(Slots.finish((int)row.get("end_slot"))).isAfter(LocalDateTime.now())) row.put("status","ENDED");
            row.put("editable",active && !Slots.passed(day,(int)row.get("start_slot")));
        }
        return rows;
    }
}

