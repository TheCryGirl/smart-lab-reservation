package lab;

import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import static lab.ReservationPolicy.*;

/**
 * No write-capable dependency. Only catalog, authorized read-only recommendations and
 * an optional enum classifier can be reached. Replies, links and identifiers are local.
 */
@Service
public class ReservationAssistant {
    record Focus(long course,long lab,long device,long material,BookingIntent.Window window) {
        static final Focus EMPTY = new Focus(0,0,0,0,null);
        boolean known() { return lab>0 || device>0 || course>0 || material>0 || window!=null; }
        void validate() {
            if (course<0 || lab<0 || device<0 || material<0) throw new Problem(400,"请重新选择有效的资源");
            if (window!=null) window.validate(LocalDate.now());
        }
    }
    record Request(String question, Focus focus) {}
    record Source(String kind, String title, String excerpt) {}
    record Reply(String answer, Focus focus, List<Source> sources, List<String> followups,
                 BookingIntent.Draft draft, List<AllocationSolver.Slot> slots, String page) {}
    private record Resources(Catalog.Lab lab, Catalog.Device device, Catalog.Course course, Catalog.Material doc,
                             boolean named) {}
    private static final List<String> START=List.of("明天下午找 D07 连续两节","B201 支持哪些课程？","怎么改期？");
    private final CatalogReader catalog;
    private final AllocationService allocation;
    private final AssistantGateway gateway;
    public ReservationAssistant(CatalogReader catalog, AllocationService allocation, AssistantGateway gateway) {
        this.catalog=catalog;
        this.allocation=allocation;
        this.gateway=gateway;
    }

    private static Reply message(String text, Focus focus, String page, List<String> next) {
        return new Reply(text,focus,List.of(),next,null,List.of(),page);
    }
    private static Reply scope() {
        return message("我只能协助本平台的实验室和设备查询、可约时段、手册与规定，以及预约操作。请说出资源名称或你要办理的事项。",
                Focus.EMPTY,"",START);
    }

    private static <T> T byId(List<T> data, Function<T,Long> id, long key) {
        if (key==0) return null;
        return data.stream().filter(x->id.apply(x)==key).findFirst()
                .orElseThrow(()->new Problem(400,"目录已更新，请重新选择资源"));
    }

    private static Resources resolve(String q, Focus prior, Catalog data) {
        var lab=BookingIntent.resource(data.labs(),Catalog.Lab::code,Catalog.Lab::name,q,"实验室");
        var dev=BookingIntent.resource(data.devices(),Catalog.Device::code,Catalog.Device::name,q,"设备");
        var course=BookingIntent.resource(data.courses(),Catalog.Course::code,Catalog.Course::name,q,"课程");
        var doc=data.materials().stream().filter(m->q.contains(BookingIntent.tidy(m.title()))).findFirst().orElse(null);
        var ids=Pattern.compile("(?<![A-Z0-9])([A-Z]{1,5}[0-9]{1,6})(?![A-Z0-9])").matcher(q);
        while(ids.find()) {
            String id=ids.group(1);
            if ((lab==null||!lab.code().equalsIgnoreCase(id)) && (dev==null||!dev.code().equalsIgnoreCase(id))
                    && (course==null||!course.code().equalsIgnoreCase(id)))
                throw new Problem(400,"当前目录没有这个资源编号，请核对后再试");
        }
        boolean named=lab!=null || dev!=null || course!=null || doc!=null;
        boolean newType=FEATURES.values().stream().flatMap(List::stream).anyMatch(q::contains);
        if (!named && !newType && !has(q,"全部房间","不限房间","所有实验室","任意实验室","不限实验室","换个资源")) {
            lab=byId(data.labs(),Catalog.Lab::id,prior.lab);
            if (!whole(q)) dev=byId(data.devices(),Catalog.Device::id,prior.device);
            course=byId(data.courses(),Catalog.Course::id,prior.course);
            doc=byId(data.materials(),Catalog.Material::id,prior.material);
        }
        if (dev!=null) {
            if (whole(q)) throw new Problem(400,"整室与单台设备只能选择一种");
            if (lab!=null && !lab.id().equals(dev.lab_id()))
                throw new Problem(400,"设备不属于所选实验室，请核对编号");
            lab=byId(data.labs(),Catalog.Lab::id,dev.lab_id());
        }
        if (doc!=null) {
            if (lab!=null && !lab.id().equals(doc.lab_id()))
                throw new Problem(400,"资料和实验室不对应，请在资源检索中核对");
            lab=byId(data.labs(),Catalog.Lab::id,doc.lab_id());
        }
        if (lab!=null && course!=null && !course.lab_ids().contains(lab.id()))
            throw new Problem(400,"所选房间不支持这门课程，请调整资源条件");
        return new Resources(lab,dev,course,doc,named);
    }

    private static Focus focus(Resources r, BookingIntent.Window window) {
        return new Focus(r.course==null?0:r.course.id(), r.lab==null?0:r.lab.id(), r.device==null?0:r.device.id(),
                r.doc==null?0:r.doc.id(), window);
    }

    public Reply answer(Auth.User user, Request request) {
        String raw=request.question==null ? "" : request.question.strip();
        if (raw.isBlank()||raw.length()>240) throw new Problem(400,"请输入 1 至 240 字的预约问题");
        if (unsafe(raw)) return scope();
        String q=BookingIntent.tidy(raw);
        if (outside(q)) return scope();
        Focus old=request.focus==null?Focus.EMPTY:request.focus;
        if (has(q,"你好","你能做什么","你会什么","有什么功能") && !asksTime(q))
            return message("我可以帮你找可约时段，查看设备归属、支持的课程和手册，也能解释冲突、改期和取消。只查询，不会替你提交。",
                    Focus.EMPTY,"",START);
        var direct=procedural(q);
        if (direct.isPresent()) return guide(direct.get());
        Catalog data=catalog.catalog();
        try {
            old.validate();
            var r=resolve(q,old,data);
            var signal=signals(q,r.named, r.device!=null, old.known());
            if (signal.options().isEmpty()) return scope();
            var choice=gateway.choose(user.id(),signal).orElseGet(()->fallback(signal));
            if (r.device==null && !signal.equipment().isEmpty()) {
                var valid=data.devices().stream().filter(d->signal.equipment().contains(d.name())).toList();
                if (choice.equipment().isEmpty() || valid.stream().filter(d->choice.equipment().equals(d.name())).count()!=1) {
                    var names=valid.stream().map(d->safe(d.code()+" "+d.name())).limit(5).toList();
                    return message(names.isEmpty()?"目录中没有匹配设备。请先核对设备编号。":
                            "请明确要用哪台设备。可选项有"+String.join("、",names)+"。请用编号重新提问。",Focus.EMPTY,"catalog",START);
                }
                var found=valid.stream().filter(d->choice.equipment().equals(d.name())).findFirst().orElseThrow();
                if (r.lab!=null && !found.lab_id().equals(r.lab.id())) throw new Problem(400,"指定实验室中没有这台设备");
                if (r.course!=null && !r.course.lab_ids().contains(found.lab_id()))
                    throw new Problem(400,"此设备所在实验室不支持所选课程");
                r=new Resources(byId(data.labs(),Catalog.Lab::id,found.lab_id()),found,r.course,null,true);
            }
            return switch (choice.intent()) {
                case TIME -> recommend(user,raw,q,r,old,data);
                case MANUAL,RULES -> documents(q,r,data,choice.intent());
                case RESOURCE -> directory(q,r,data);
                default -> scope();
            };
        } catch (Problem ex) {
            if (ex.status!=400) throw ex;
            return message(ex.getMessage()+"。也可以在资源检索中重新选择。",Focus.EMPTY,"catalog",START);
        }
    }

    private Reply recommend(Auth.User user, String raw, String q, Resources r, Focus old, Catalog data) {
        if (!user.can_book()) return message("当前账号可以查看资源，预约权限暂未开启。请联系管理员。",focus(r,null),"catalog",START);
        StringBuilder phrase=new StringBuilder(raw);
        if (r.device!=null) phrase.append("，").append(r.device.code());
        else if (r.lab!=null) phrase.append("，").append(r.lab.code());
        if (r.course!=null) phrase.append("，").append(r.course.code());
        if (r.lab==null && r.course==null && !whole(q) && !has(q,"实验室","房间") && old.window==null)
            return message("你想约整间实验室，还是一台设备？请告诉我编号、日期和所需节数。",Focus.EMPTY,"assist",START);
        var d=BookingIntent.parse(phrase.toString(),data,LocalDate.now(),r.named?null:old.window);
        var need=new AllocationSpace.Need(d.lab_id(),d.device_id(),d.course_id(),d.first(),d.last(),d.length());
        var options=allocation.suggest(user,new AllocationService.Query(d.day(),d.days(),need,d.priority(),0,0));
        var picks=options.choices().stream().limit(3).toList();
        String text;
        if (picks.isEmpty()) {
            String why=String.join("、",options.blocked().keySet());
            text="当前没有满足全部条件的连续时段。"+(why.isBlank()?"":"排除原因有"+why+"。")+"可以扩大范围或换一天。";
        } else {
            text="查到 "+options.feasible()+" 个可行时段。"
                    +("EARLIEST".equals(d.priority())?"按开始时间排序。":"优先保留更多可连约的空档。")
                    +"时段尚未锁定，最终以周表提交结果为准。";
        }
        if (!d.hints().isEmpty()) text+="\n"+String.join("。",d.hints())+"。";
        return new Reply(text,focus(r,BookingIntent.Window.of(d)),List.of(),List.of("换成后天呢？","优先最早可约","预约冲突怎么办？"),
                d,picks,"");
    }

    // Metadata and excerpts are quoted as plain text only. Never send catalog text to the classifier.
    static String safe(String text) {
        if (text==null || unsafe(text)) return "该字段请在资源目录核对";
        return text.length()>360 ? text.substring(0,360)+"…" : text;
    }

    private static Reply documents(String q, Resources r, Catalog data, Intent intent) {
        String kind=intent==Intent.RULES?"RULE":"MANUAL";
        if (r.doc!=null && has(q,"这份","该资料","当前资料")) kind=r.doc.type();
        final String type=kind;
        if (r.lab==null && r.course==null)
            return message("请告诉我设备或实验室编号，例如“D07 的手册”或“A301 的管理办法”。",Focus.EMPTY,"catalog",START);
        var matches=data.materials().stream().filter(d->d.type().equals(type))
                .filter(d->r.lab==null||r.lab.id().equals(d.lab_id()))
                .filter(d->r.course==null||r.course.lab_ids().contains(d.lab_id()))
                .sorted(Comparator.comparingInt(d->r.doc!=null&&r.doc.id().equals(d.id())?0:1)).limit(4).toList();
        var sources=matches.stream().map(d->new Source(type.equals("RULE")?"管理办法":"操作手册",
                safe(d.title()),safe(d.content()))).toList();
        String text=sources.isEmpty()?"当前范围内暂未登记这类资料，请向管理员确认。":
                "查到《"+sources.get(0).title()+"》。"+(r.device!=null?"资料按实验室归档，请核对是否适用于该设备。":"")
                +"请展开下方资料查看摘录，具体操作以完整手册和教师要求为准。";
        return new Reply(text,focus(r,null),sources,List.of("这间实验室支持哪些课程？","如何预约？"),null,List.of(),"catalog");
    }

    private static Reply directory(String q, Resources r, Catalog data) {
        var sources=new ArrayList<Source>();
        List<String> tips=List.of("怎么预约？","查找 D07 的手册");
        String answer;
        if (r.course!=null && (r.lab==null||has(q,"哪些实验室","哪些房间","哪里","哪间","哪个实验室"))) {
            var rooms=data.labs().stream().filter(l->r.course.lab_ids().contains(l.id()))
                    .map(l->safe(l.code()+" "+l.name())).toList();
            answer=safe(r.course.name())+" 支持的实验室有"+String.join("、",rooms)+"。实际空档以周表为准。";
            tips=List.of("明天下午这门课程需要整室两节","如何预约？");
        } else if (r.lab!=null) {
            var lab=r.lab;
            String place=safe(lab.code()+" "+lab.name())+"，位置在"+safe(lab.location())+"。";
            if (has(q,"哪些课程","支持的课程","什么课程","可开课程","哪些课","上什么课")) {
                var courses=data.courses().stream().filter(c->c.lab_ids().contains(lab.id())).map(c->safe(c.code()+" "+c.name())).toList();
                answer=place+(courses.isEmpty()?"暂未登记课程。":"\n支持课程有"+String.join("、",courses)+"。");
            } else if (has(q,"哪些设备","有什么设备","设备清单","有什么仪器")) {
                var devices=data.devices().stream().filter(d->d.lab_id().equals(lab.id())).map(d->safe(d.code()+" "+d.name())).toList();
                answer=place+(devices.isEmpty()?"暂未登记设备。":"\n"+String.join("\n",devices));
            } else if (r.device!=null) {
                answer=safe(r.device.code()+" "+r.device.name())+" 属于 "+place+"\n登记用途为"+safe(r.device.description())+"。";
                sources.add(new Source("设备目录",safe(r.device.name()),safe(r.device.description())));
            } else answer=place+"\n"+safe(lab.description());
            sources.add(new Source("实验室目录",safe(lab.code()+" "+lab.name()),safe(lab.location())));
            tips=List.of(r.device==null?"明天下午预约这里整室两节":"明天下午帮我约它两节","查看操作手册","这间实验室的规定");
        } else if (has(q,"课程")) {
            answer="资源目录中的课程有"+String.join("、",data.courses().stream().map(c->safe(c.code()+" "+c.name())).toList())+"。可以用课程编号查可用房间。";
        } else if (has(q,"设备","仪器")) {
            answer="可以按名称、用途或编号查设备。请告诉我具体的实验室或设备，例如“B201 有哪些设备”。";
        } else {
            answer="已登记的实验室有"+String.join("、",data.labs().stream().map(l->safe(l.code()+" "+l.name())).toList())+"。请用编号查房间、支持课程或设备。";
        }
        return new Reply(answer,focus(r,null),sources,tips,null,List.of(),"catalog");
    }

    private static Reply guide(Intent intent) {
        String text=switch(intent) {
            case HOURS -> "北辰校区每天 10 节，每节 45 分钟。以下为北京时间，空档以周表为准。\n\n"
                    +java.util.stream.IntStream.rangeClosed(1,10)
                    .mapToObj(i->"第 "+i+" 节　"+Slots.begin(i)+"–"+Slots.finish(i))
                    .collect(java.util.stream.Collectors.joining("\n"));
            case MOVE -> "进入“我的预约”，在未开始的有效记录中选择改期。可调整同一资源的日期和节次。新时段不可用时，原单会保留。";
            case CANCEL -> "进入“我的预约”，找到未开始的有效记录，点击取消并再次确认。取消后可以在记录和站内信里核对。我不会替你取消。";
            case CONFLICT -> "课程或整室预约会占用整间实验室。已约一台设备时，其他设备仍可并行使用，但不能再约整室。若有冲突，请点“找替代时段”再核对周表。";
            case GUIDE -> "在“时段推荐”中选择房间、整室或设备和连续节数。查找后进入周表，核对日期与节次并确认提交。课表由管理员预检并确认导入，已生效预约不会被直接覆盖。";
            case MINE -> "打开“我的预约”可按单号、日期或状态查询本人记录。这里不展示他人的记录，也不代替你修改订单。";
            case NOTICE -> "预约成功、改期和取消后可在站内信中查看通知。消息仅对本人可见。";
            case ACCOUNT -> "师生按模拟名册实名注册后登录。若预约权限被停用，请联系管理员核对。不要在聊天中提交个人信息。";
            case REPORT -> "推荐时先排除不可约时段，再按连续两节的剩余窗口或最早时间排序。管理员还可对同一天多笔需求推演分配。利用率按有效占用节次除以可约节次计算，扣除课程和停用时段。";
            default -> "";
        };
        String page=switch(intent) {
            case CANCEL,MOVE,MINE -> "bookings";
            case NOTICE -> "messages";
            case GUIDE,CONFLICT,REPORT,HOURS -> "assist";
            default -> "";
        };
        return message(text,Focus.EMPTY,page,START);
    }
}
