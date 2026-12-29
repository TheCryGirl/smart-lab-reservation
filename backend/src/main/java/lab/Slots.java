package lab;

import java.time.*;
import java.util.*;

public final class Slots {
    /** 北辰校区作息，对齐 Easy 课表 beichenSlots，按北京时间解释。 */
    public record Period(String start, String end) {}

    static final List<Period> PERIODS = List.of(
        new Period("08:30", "09:15"),
        new Period("09:20", "10:05"),
        new Period("10:25", "11:10"),
        new Period("11:15", "12:00"),
        new Period("14:00", "14:45"),
        new Period("14:50", "15:35"),
        new Period("15:55", "16:40"),
        new Period("16:45", "17:30"),
        new Period("18:40", "19:25"),
        new Period("19:30", "20:15")
    );
    private static final List<LocalTime> START = PERIODS.stream().map(p -> LocalTime.parse(p.start())).toList();
    private static final List<LocalTime> END = PERIODS.stream().map(p -> LocalTime.parse(p.end())).toList();

    private Slots() {}
    public static LocalTime begin(int slot) {return START.get(slot-1);}
    public static LocalTime finish(int slot) {return END.get(slot-1);}
    public static void validate(LocalDate day,int first,int last) {
        if(day==null || first<1 || last>10 || first>last)
            throw new Problem(400,"请选择同日第 1 至 10 节之间的连续时段");
    }
    static boolean passed(LocalDate day,int slot) {
        return passed(day, slot, LocalDateTime.now());
    }
    static boolean passed(LocalDate day, int slot, LocalDateTime now) {
        return !day.atTime(begin(slot)).isAfter(now);
    }
    static boolean visible(LocalDate day) {
        return visible(day, LocalDate.now());
    }
    static boolean visible(LocalDate day, LocalDate today) {
        long days=day.toEpochDay()-today.toEpochDay();
        return days>=-27 && days<=27;
    }
    static boolean overlaps(int a,int b,int c,int d) {return a<=d && c<=b;}
    static boolean clashes(long one,long other) {return one==0 || other==0 || one==other;}
}

