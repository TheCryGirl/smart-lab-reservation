package lab;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class CalendarService {
    private final JdbcTemplate db;
    private final boolean optimized;

    public CalendarService(JdbcTemplate db, @Value("${LAB_OPTIMIZED:true}") boolean optimized) {
        this.db=db;
        this.optimized=optimized;
    }

    public record Cell(LocalDate day, int slot, String state, String reason) {}
    public record Span(long lab_id,long device_id,LocalDate day,int start_slot,int end_slot,Boolean is_open) {}
    record Entry(LocalDate day, int first,int last,long device,long id,String state,String reason) {}

    String resource(long room,long device,boolean lock) {
        List<String> codes=db.queryForList("SELECT code FROM lab WHERE id=?"+(lock?" FOR UPDATE":""),String.class,room);
        if(codes.isEmpty()) throw new Problem(400,"实验室不存在");
        if(device==0) return codes.get(0)+" 整室";
        var units=db.queryForList("SELECT code FROM device WHERE id=? AND lab_id=?",String.class,device,room);
        if(units.isEmpty()) throw new Problem(400,"设备不属于所选实验室");
        return codes.get(0)+" 设备 "+units.get(0);
    }

    List<Entry> collect(long room,LocalDate from,LocalDate to) {
        List<Entry> entries=new ArrayList<>();
        entries.addAll(db.query("""
            SELECT day,slot,device_id,is_open FROM availability WHERE lab_id=? AND day BETWEEN ? AND ?
            """,(rs,i)->new Entry(rs.getDate(1).toLocalDate(),rs.getInt(2),rs.getInt(2),rs.getLong(3),0,
                    rs.getBoolean(4)?"OPEN":"OFF","开放设置"),room,from,to));
        entries.addAll(db.query("""
            SELECT day,start_slot,end_slot FROM schedule WHERE lab_id=? AND day BETWEEN ? AND ?
            """,(rs,i)->new Entry(rs.getDate(1).toLocalDate(),rs.getInt(2),rs.getInt(3),0,0,
                    "COURSE","实验课占用整室"),room,from,to));
        entries.addAll(db.query("""
            SELECT day,start_slot,end_slot,device_id,id FROM booking WHERE lab_id=? AND day BETWEEN ? AND ? AND status='ACTIVE'
            """,(rs,i)->new Entry(rs.getDate(1).toLocalDate(),rs.getInt(2),rs.getInt(3),rs.getLong(4),rs.getLong(5),
                    "BOOKED",rs.getLong(4)==0?"整室已预约":"设备已预约"),room,from,to));
        return entries;
    }

    static Cell decide(List<Entry> entries,LocalDate day,int slot,long device,long exclude) {
        return decideAt(entries, day, slot, device, exclude, LocalDateTime.now());
    }

    static Cell decideAt(List<Entry> entries, LocalDate day, int slot, long device, long exclude, LocalDateTime now) {
        if(Slots.passed(day,slot,now)) return new Cell(day,slot,"PAST","该节次已经开始");
        boolean open=Slots.visible(day, now.toLocalDate());
        boolean disabled=false;
        for(Entry e:entries) {
            if(!day.equals(e.day) || slot<e.first || slot>e.last) continue;
            if(e.state.equals("OFF") || e.state.equals("OPEN")) {
                if(e.device==0) open=e.state.equals("OPEN");
                else if(e.device==device) disabled=e.state.equals("OFF");
            } else if((e.id==0 || e.id!=exclude) && Slots.clashes(device,e.device)) {
                return new Cell(day,slot,e.state,e.reason);
            }
        }
        if(!open) return new Cell(day,slot,"CLOSED","实验室未开放");
        if(disabled) return new Cell(day,slot,"DISABLED","该设备停用");
        return new Cell(day,slot,"FREE","可预约");
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public List<Cell> week(long room,long device,LocalDate start) {
        resource(room,device,false);
        List<Cell> result=new ArrayList<>(70);
        List<Entry> range=optimized?collect(room,start,start.plusDays(6)):List.of();
        for(int i=0;i<7;i++) {
            LocalDate day=start.plusDays(i);
            List<Entry> entries=optimized?range:collect(room,day,day);
            for(int slot=1;slot<=10;slot++) result.add(decide(entries,day,slot,device,0));
        }
        return result;
    }

    void ensureFree(Span span,long exclude) {
        var entries=collect(span.lab_id,span.day,span.day);
        for(int slot=span.start_slot;slot<=span.end_slot;slot++) {
            var cell=decide(entries,span.day,slot,span.device_id,exclude);
            if(!cell.state.equals("FREE"))
                throw new Problem(409,span.day+" 第 "+slot+" 节"+cell.reason+"，请选择其他时段");
        }
    }

    @Transactional
    public void configure(long actor,Span s) {
        Slots.validate(s.day,s.start_slot,s.end_slot);
        if(s.is_open==null || Slots.passed(s.day,s.start_slot)) throw new Problem(400,"请选择未来节次和有效状态");
        resource(s.lab_id,s.device_id,true);
        if(!s.is_open) {
            var impacts=db.queryForList("""
                SELECT id FROM booking WHERE lab_id=? AND day=? AND status='ACTIVE'
                AND start_slot<=? AND end_slot>=? AND (?=0 OR device_id=?)
                """,Long.class,s.lab_id,s.day,s.end_slot,s.start_slot,s.device_id,s.device_id);
            if(!impacts.isEmpty()) throw new Problem(409,"第 "+s.start_slot+"–"+s.end_slot+" 节影响预约 "+impacts+"，设置未更改");
            if(s.device_id!=0 && !db.queryForList("""
                SELECT id FROM schedule WHERE lab_id=? AND day=? AND start_slot<=? AND end_slot>=?
                AND FIND_IN_SET(?,device_ids)>0
                """,Long.class,s.lab_id,s.day,s.end_slot,s.start_slot,s.device_id).isEmpty())
                throw new Problem(409,"排课需要这台设备，无法停用");
        }
        for(int i=s.start_slot;i<=s.end_slot;i++) db.update("""
                INSERT INTO availability(lab_id,device_id,day,slot,is_open) VALUES(?,?,?,?,?)
                ON DUPLICATE KEY UPDATE is_open=?
                """,s.lab_id,s.device_id,s.day,i,s.is_open,s.is_open);
        db.update("INSERT INTO audit_log(actor_id,action,target_id,detail) VALUES(?,'AVAILABILITY',?,?)",
                actor,s.lab_id,s.toString());
    }
}

