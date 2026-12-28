package lab;

import java.time.*;
import java.util.*;

public final class Slots {
    private static final List<LocalTime> START=List.of("08:00","08:50","10:00","10:50","14:00",
        "14:50","16:00","16:50","19:00","19:50").stream().map(LocalTime::parse).toList();

    private Slots() {}
    public static LocalTime begin(int slot) {return START.get(slot-1);}
    public static LocalTime finish(int slot) {return begin(slot).plusMinutes(45);}
    public static void validate(LocalDate day,int first,int last) {
        if(day==null || first<1 || last>10 || first>last)
            throw new Problem(400,"请选择同日第 1 至 10 节之间的连续时段");
    }
    static boolean passed(LocalDate day,int slot) {
        return !day.atTime(begin(slot)).isAfter(LocalDateTime.now());
    }
    static boolean visible(LocalDate day) {
        long days=day.toEpochDay()-LocalDate.now().toEpochDay();
        return days>=-27 && days<=27;
    }
    static boolean overlaps(int a,int b,int c,int d) {return a<=d && c<=b;}
    static boolean clashes(long one,long other) {return one==0 || other==0 || one==other;}
}

