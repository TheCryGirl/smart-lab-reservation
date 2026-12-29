package lab;

import java.text.Normalizer;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.function.Function;
import java.util.regex.*;

/** Converts text to editable criteria only. Never returns an authorization or a booking. */
final class BookingIntent {
    private static final String NUMBER = "(10|[1-9一二两三四五六七八九十])";
    private static final Pattern ISO = Pattern.compile("(?<!\\d)(\\d{4})[-年/](\\d{1,2})[-月/](\\d{1,2})(?:日|号)?(?!\\d)");
    private static final Pattern SHORT = Pattern.compile("(?<!\\d)(\\d{1,2})月(\\d{1,2})[日号]?");
    private static final Pattern WEEK = Pattern.compile("(下下|下|本|这)?(?:周|星期|礼拜)([一二三四五六日天1-7])");
    private static final Pattern RANGE = Pattern.compile("(?<![A-Z0-9])第?" + NUMBER + "(?:节)?(?:至|到|[-~—–])第?" + NUMBER + "节");
    private static final Pattern FIRST = Pattern.compile("第" + NUMBER + "节");
    private static final Pattern EXPLICIT = Pattern.compile(
            "(?<![A-Z0-9])第?([0-9零〇一二三四五六七八九十两百]+)(?:个)?(?:小节|节|(?=[至到~—–-]第?[0-9零〇一二三四五六七八九十两百]+节))");
    private static final Pattern CLOCK = Pattern.compile(
            "(?<![A-Z0-9])([0-9]{1,2}|[一二三四五六七八九十两]{1,2})(?:点(?:([0-9]{1,2}|半)分?)?|:([0-9]{2}))");
    private static final Pattern NAMED_DAY = Pattern.compile(
            "大后天|后天|明天|今天|明早|明晚|今早|今晚|(?:周|星期|礼拜)[一二三四五六日天1-7]");
    private static final Pattern LENGTH = Pattern.compile("(?<![A-Z0-9])(?:连续|连着|连约|连上|连|需要|共|约|要|用|上)?" + NUMBER + "(?:个)?(?:小节|节课|节)");
    private static final Pattern DAYS = Pattern.compile("(?:最近|接下来|今后|未来|往后|连续)" + NUMBER + "天");
    private static final Set<String> GENERIC = Set.of("实验室","工作站","实验台","实验课","实验设备","做实验","实验楼","实验教");

    record Draft(LocalDate day, int days, long lab_id, long device_id, long course_id,
                 int first, int last, int length, String priority, List<String> hints) {}

    private BookingIntent() {}

    static String tidy(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFKC)
                .toUpperCase(Locale.ROOT).replaceAll("(?<=[A-Z0-9])\\s+(?=[A-Z0-9])", "，")
                .replaceAll("\\s+", "");
    }

    private static int number(String s) {
        if ("两".equals(s)) return 2;
        int n = "〇一二三四五六七八九十".indexOf(s);
        return n >= 0 ? n : Integer.parseInt(s);
    }

    private static void checkAmbiguity(String text) {
        var specified = EXPLICIT.matcher(text);
        while (specified.find()) {
            if (!specified.group(1).matches(NUMBER))
                throw new Problem(400, "节次与连续节数只能是 1 至 10，请核对时间条件");
        }
        var named = NAMED_DAY.matcher(text);
        var exact = ISO.matcher(text);
        var month = SHORT.matcher(text);
        if ((named.find() && named.find()) || (exact.find() && exact.find()) || (month.find() && month.find())
                || Pattern.compile("[A-Z]+[0-9]+[A-Z]+[0-9]+").matcher(text).find())
            throw new Problem(400, "请分开资源编号，并一次描述一个日期或连续的天数范围");
        if (text.matches(".*(点一刻|点三刻|[0-9]小时|[一二两三四五六七八九十]小时|分钟).*"))
            throw new Problem(400, "请按教学节次指定时长，例如“下午第 5 节起，连续两节”");
    }

    private static Integer clockStart(String text) {
        var match = CLOCK.matcher(text);
        if (!match.find()) return null;
        int hour, minute;
        try {
            hour = number(match.group(1));
            String m = match.group(2) != null ? match.group(2) : match.group(3);
            minute = m == null ? 0 : "半".equals(m) ? 30 : Integer.parseInt(m);
        } catch (NumberFormatException ex) { throw new Problem(400, "请使用教学节次或数字钟点"); }
        if (hour < 12 && (text.contains("下午") || text.contains("晚"))) hour += 12;
        if (match.find()) throw new Problem(400, "请改用起止节次描述区间，例如“第 5 到 6 节”");
        for (int i = 1; i <= 10; i++)
            if (Slots.begin(i).getHour() == hour && Slots.begin(i).getMinute() == minute) return i;
        throw new Problem(400, "这个钟点与上课起始时间不一致，请在周表核对后选择节次");
    }

    private static boolean containsCode(String phrase, String code) {
        return Pattern.compile("(?<![A-Z0-9])" + Pattern.quote(tidy(code)) + "(?![A-Z0-9])")
                .matcher(phrase).find();
    }

    static <T> T resource(List<T> list, Function<T,String> code, Function<T,String> name,
                                  String text, String label) {
        var hits = new LinkedHashSet<T>();
        for (T x : list) {
            String title = tidy(name.apply(x));
            if (containsCode(text, code.apply(x)) || (!title.isEmpty() && text.contains(title))) hits.add(x);
        }
        if (hits.isEmpty()) {
            // A colloquial substring such as 示波器 can be used if it identifies a unique item.
            for (T x : list) {
                String title = tidy(name.apply(x));
                for (int i = 0; i + 3 <= title.length(); i++) {
                    String part = title.substring(i, i + 3);
                    if (!GENERIC.contains(part) && !part.contains("实验") && text.contains(part)) {
                        hits.add(x); break;
                    }
                }
            }
        }
        if (hits.size() > 1) throw new Problem(400, "出现多个" + label + "，请一次指定一个编号或手动选择");
        return hits.stream().findFirst().orElse(null);
    }

    private static LocalDate readDay(String text, LocalDate today) {
        var iso = ISO.matcher(text);
        if (iso.find()) return LocalDate.of(Integer.parseInt(iso.group(1)),Integer.parseInt(iso.group(2)),Integer.parseInt(iso.group(3)));
        var shortDate = SHORT.matcher(text);
        if (shortDate.find()) {
            int month = Integer.parseInt(shortDate.group(1)), date = Integer.parseInt(shortDate.group(2));
            int year = today.getYear() + (month < today.getMonthValue() ? 1 : 0);
            return LocalDate.of(year, month, date);
        }
        if (text.contains("大后天")) return today.plusDays(3);
        if (text.contains("后天")) return today.plusDays(2);
        if (text.contains("明天") || text.contains("明早") || text.contains("明晚")) return today.plusDays(1);
        if (text.contains("今天") || text.contains("今晚") || text.contains("今早")) return today;
        var week = WEEK.matcher(text);
        if (week.find()) {
            String day = week.group(2);
            int weekday = "日天".contains(day) ? 7 : number(day);
            if (week.group(1) == null) return today.with(TemporalAdjusters.nextOrSame(DayOfWeek.of(weekday)));
            int offset = week.group(1).equals("下下") ? 14 : week.group(1).equals("下") ? 7 : 0;
            return today.with(DayOfWeek.MONDAY).plusDays(offset + weekday - 1L);
        }
        if (text.contains("下周") || text.contains("下星期"))
            return today.with(TemporalAdjusters.next(DayOfWeek.MONDAY));
        return null;
    }

    record Window(LocalDate day,int days,int first,int last,int length,String priority) {
        static Window of(Draft d) { return new Window(d.day, d.days, d.first, d.last, d.length, d.priority); }
        void validate(LocalDate today) {
            AllocationSpace.range(day, days, today);
            if (first<1 || last>10 || length<1 || length>last-first+1
                    || !("PRESERVE".equals(priority)||"EARLIEST".equals(priority)))
                throw new Problem(400,"原查询条件无效，请重新描述时段");
        }
    }

    static Draft parse(String phrase, Catalog catalog, LocalDate today) {
        return parse(phrase, catalog, today, null);
    }
    static Draft parse(String phrase, Catalog catalog, LocalDate today, Window previous) {
        if (previous!=null) previous.validate(today);
        String text = tidy(phrase);
        checkAmbiguity(text);
        if (Pattern.compile("取消预约|删除预约|改密|查订单|帮我取消|查他人").matcher(text).find())
            throw new Problem(400, "助手只负责查找空档。变更已有预约请在“我的预约”中操作");
        var lab = resource(catalog.labs(), Catalog.Lab::code, Catalog.Lab::name, text, "实验室");
        var device = resource(catalog.devices(), Catalog.Device::code, Catalog.Device::name, text, "设备");
        var course = resource(catalog.courses(), Catalog.Course::code, Catalog.Course::name, text, "课程");
        var codes = Pattern.compile("(?<![A-Z0-9])([A-Z]{1,5}[0-9]{1,6})(?![A-Z0-9])").matcher(text);
        while (codes.find()) {
            String code = codes.group(1);
            if ((lab == null || !code.equals(tidy(lab.code()))) && (device == null || !code.equals(tidy(device.code())))
                    && (course == null || !code.equals(tidy(course.code()))))
                throw new Problem(400, "未找到指定编号，请先在资源检索中核对");
        }
        if (device != null && lab != null && !device.lab_id().equals(lab.id()))
            throw new Problem(400, "指定设备不属于该实验室，请核对房间与设备编号");
        if (device != null && (text.contains("整室") || text.contains("整间")))
            throw new Problem(400, "整室与单台设备请二选一");
        if (device == null && Pattern.compile("设备|仪器|工作站|实验台|一台").matcher(text).find())
            throw new Problem(400, "请补充具体设备名称或编号，或在下方选择设备");
        if (course == null && Pattern.compile("课程|上课").matcher(text).find())
            throw new Problem(400, "请指定课程名称或编号，或在下方选择支持的课程");
        long room = device != null ? device.lab_id() : lab == null ? 0 : lab.id();
        if (course != null && room > 0 && !course.lab_ids().contains(room))
            throw new Problem(400, "所选实验室不支持该课程，请调整资源条件");

        var hints = new ArrayList<String>();
        LocalDate day;
        int days = 1;
        var durationDays = DAYS.matcher(text);
        boolean span = durationDays.find();
        try {
            day = readDay(text, today);
            boolean weekOnly = !WEEK.matcher(text).find() && (text.contains("下周") || text.contains("下星期"));
            if (text.contains("周末")) {
                if (text.contains("下周末")) day = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)).plusDays(5);
                else day = today.getDayOfWeek() == DayOfWeek.SUNDAY ? today : today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY));
                days = day.getDayOfWeek() == DayOfWeek.SUNDAY ? 1 : 2;
            }
            else if (span) days = number(durationDays.group(1));
            else if (weekOnly) days = 7;
            if (day == null && span) day = today;
            if (day == null && (text.contains("本周") || text.contains("这周"))) {
                day = today;
                days = 8 - today.getDayOfWeek().getValue();
            }
        } catch (DateTimeException ex) { throw new Problem(400, "日期无效，请使用有效的年月日"); }
        Integer first = null, last = null, length = null;
        var range = RANGE.matcher(text);
        var precise = FIRST.matcher(text);
        int parts = 0;
        if (Pattern.compile("上午|早上|明早|今早").matcher(text).find()) { first = 1; last = 4; parts++; }
        if (text.contains("下午")) { first = 5; last = 8; parts++; }
        if (Pattern.compile("晚上|晚间|今晚|明晚").matcher(text).find()) { first = 9; last = 10; parts++; }
        if (parts > 1 || Pattern.compile("或者|还是|不要|除了|除外|不想|但不|避开|不在|不含").matcher(text).find())
            throw new Problem(400, "请先选一个可接受的时间范围。排除、并列条件可分次查询");
        if (range.find()) {
            int a = number(range.group(1)), b = number(range.group(2));
            if (first != null && (a < first || b > last)) throw new Problem(400, "节次与上午、下午或晚间范围不一致");
            first = a; last = b; length = b - a + 1;
            var sub = LENGTH.matcher(text.substring(range.end()));
            if (sub.find()) length = number(sub.group(1));
        } else if (precise.find()) {
            int start = number(precise.group(1));
            var continuing = LENGTH.matcher(text.substring(precise.end()));
            length = continuing.find() ? number(continuing.group(1)) : 1;
            if (first != null && (start < first || start + length - 1 > last))
                throw new Problem(400, "节次与所选时间范围不一致");
            first = start; last = start + length - 1;
        } else {
            var count = LENGTH.matcher(text);
            if (count.find()) length = number(count.group(1));
        }
        Integer clock = clockStart(text);
        if (clock != null) {
            if (first != null && (clock < first || clock > last))
                throw new Problem(400, "指定钟点和节次不一致");
            if (length == null) length = 1;
            if (last != null && clock + length - 1 > last) throw new Problem(400, "指定时间不足以容纳连续节次");
            first = clock;
            last = first + length - 1;
        }
        if (previous!=null) {
            if (day==null) { day=previous.day; days=previous.days; }
            if (first==null && last==null && !text.contains("全天")) { first=previous.first; last=previous.last; }
            if (length==null) length=previous.length;
        }
        if (room == 0 && course == null && day == null && first == null && length == null
                && !ReservationPolicy.whole(text))
            throw new Problem(400, "请给出预约条件，例如“明天下午用 D07 连续两节”");
        if (day == null) { day = today.plusDays(1); hints.add("未指定日期，暂按明天"); }
        if (room == 0) hints.add(course == null ? "未指定资源，暂查所有整室" : "按课程筛选支持的整室");
        if (first == null) first = 1;
        if (last == null) last = 10;
        if (length == null) { length = 1; hints.add("未指定时长，暂按 1 节"); }
        AllocationSpace.range(day, days, today);
        if (first < 1 || last > 10 || length < 1 || length > last - first + 1)
            throw new Problem(400, "当前时间范围容不下所需连续节数，请扩大范围");
        String priority = text.contains("最早") || text.contains("尽早") || text.contains("越早")
                ? "EARLIEST" : "PRESERVE";
        if (previous!=null && !ReservationPolicy.has(text,"最早","尽早","越早","连约空档","保留"))
            priority=previous.priority;
        return new Draft(day, days, room, device == null ? 0 : device.id(), course == null ? 0 : course.id(),
                first, last, length, priority, hints);
    }
}
