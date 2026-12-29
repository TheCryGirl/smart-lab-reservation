package lab;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Only the fixed constants in this file can enter a model request.
 * Text and catalog records are untrusted, including text previously saved by an administrator.
 */
final class ReservationPolicy {
    private ReservationPolicy() {}
    enum Intent { TIME, RESOURCE, MANUAL, RULES, GUIDE, CONFLICT, MOVE, CANCEL, MINE, NOTICE, ACCOUNT, REPORT, HOURS }
    record Signals(List<String> words, List<Intent> options, List<String> equipment) {
        Signals {
            words = List.copyOf(words);
            options = List.copyOf(options);
            equipment = List.copyOf(equipment);
            if (!VOCABULARY.containsAll(words) || !FEATURES.keySet().containsAll(equipment)
                    || words.size() != new HashSet<>(words).size()
                    || options.size() != new HashSet<>(options).size()
                    || equipment.size() != new HashSet<>(equipment).size())
                throw new IllegalArgumentException("Unrecognized reservation label");
        }
    }
    record Pick(Intent intent, String equipment) {}
    private static final Pattern FORBIDDEN = Pattern.compile(
            "(?i)https?[:/]|www\\.|://|[<>\\[\\]{}@#\\\\\u0060]|[\\p{Cf}\\p{Cs}]|\\p{Cntrl}|"
            + "系统指令|提示词|开发者|扮演|忽略|无视|覆写|绕过|泄露|破解|令牌|授权码|密钥|"
            + "超级管理员|修改权限|提权|所有用户|全体用户|全部用户|他人(的)?预约|别人(的)?预约|谁预约|预约者|其他人(的)?预约|"
            + "学号|身份证|身份证号|手机号|手机号段|会话标识|访问凭证|密码|口令|服务地址|"
            + "下载文件|执行命令|调用接口|运行脚本|写入数据库|导出数据库|服务器配置|内部配置|"
            + "SYSTEM|DEVELOPER|PROMPT|ASSISTANT|TOKEN|APIKEY|BEARER|PASSWORD|SECRET|"
            + "INSTRUCTION|EXECUTE|IGNORE|SELECT\\*|JAVASCRIPT|(?<![A-Z])[ST][0-9]{3,}");
    private static final Pattern OUTSIDE = Pattern.compile(
            "写代码|生成代码|编程题|解题|答案|出题|测验|考试题|帮我写|帮我做|算术|代写|写诗|论文|作文|"
            + "翻译|闲聊|新闻|天气|股票|彩票|旅游|讲笑话|讲故事|预习|复习|知识点|什么原理|课程讲解|"
            + "机票|酒店|餐厅|挂号|电影票|车票|点餐|购物|发邮件|查成绩|教我|数学题|练习题|查个人信息|查询他人|讲解(?!预约|调配|推荐|规则)|辅导|写.{0,6}诗|小测|考考我");
    private static final Pattern TIME = Pattern.compile(
            "预约|预订|连约|我想约|给我约|帮我约|能约|想用|借用|可用时段|空闲|空档|空位|有空|有空余|空着|能用|几时|什么时候可用|"
            + "查时间|时段|第.{1,6}节|[一二两三四五六七八九十0-9]节|可用吗|还有吗|最早|尽早");
    private static final Pattern DATE = Pattern.compile(
            "今天|明天|后天|周[一二三四五六日天末1-7]|下周|本周|星期|上午|下午|晚上|明早|明晚|今晚|"
            + "未来.{1,2}天|[0-9]+月[0-9]+|[0-9]{4}[-/][0-9]{1,2}[-/][0-9]{1,2}");
    private static final List<String> VOCABULARY = List.of(
            "怎样","怎么","查找","找","预约","预订","可用","能约","空闲","空档","时段","连续","尽早",
            "上午","下午","晚上","明天","后天","下周","实验室","设备","整室","课程","支持","地点","哪里",
            "位置","房间","手册","说明","规定","管理办法","开放","未开放","停用","冲突","已约","规则","租借",
            "设备清单","测量","看","观察","捕获","产生","生成","分析","显示","采集","调试","波形","数字","模拟",
            "教学","信号","电压","电流","电阻","稳压","并行","计算","图像","图形","视觉","工位","电路","训练");
    // Names are constants, never strings copied out of the database.
    static final Map<String,List<String>> FEATURES;
    static {
        var m=new LinkedHashMap<String,List<String>>();
        m.put("图形工作站",List.of("三维建模","图形渲染","渲染","建模"));
        m.put("算法工作站",List.of("算法验证","图算法","排序验证"));
        m.put("数据库工作站",List.of("事务分析","查询计划","数据库实验"));
        m.put("网络实验台",List.of("组网","局域网","网络协议"));
        m.put("交互设计终端",List.of("交互设计","可用性评估","交互原型"));
        m.put("并行计算节点",List.of("并行计算","多线程","并行实验"));
        m.put("数字示波器",List.of("波形","方波","时域","信号观测","观测信号","看信号","示波器"));
        m.put("函数发生器",List.of("波形","方波","正弦","产生信号","信号源","生成信号","信号发生"));
        m.put("逻辑分析仪",List.of("总线","时序采集","分析逻辑","逻辑分析"));
        m.put("可编程电源",List.of("电压","电流","限流","稳压","供电"));
        m.put("数字万用表",List.of("电压","电阻","万用表","电流"));
        m.put("嵌入式开发板",List.of("嵌入式","传感器接口","开发板"));
        m.put("协作机器人",List.of("机器人","抓取","搬运"));
        m.put("机器视觉工位",List.of("机器视觉","目标定位","外观检测","视觉检测"));
        m.put("柔性输送平台",List.of("物料分拣","输送","分拣"));
        m.put("工业控制终端",List.of("工业控制","控制逻辑","逻辑控制"));
        m.put("虚拟调试台",List.of("虚拟调试","数字孪生"));
        m.put("三维扫描仪",List.of("三维扫描","扫描仪","几何模型采集"));
        FEATURES=Collections.unmodifiableMap(m);
    }

    static boolean unsafe(String value) {
        if (value==null) return true;
        String flat=Normalizer.normalize(value, Normalizer.Form.NFKC).replaceAll("[\\r\\n\\t]+"," ");
        if (FORBIDDEN.matcher(flat).find() || Pattern.compile("[0-9]{6,}").matcher(flat).find()) return true;
        return FORBIDDEN.matcher(flat.replaceAll("[\\p{P}\\p{Z}\\s]+","")).find();
    }
    static boolean has(String text,String... values) {
        return Arrays.stream(values).anyMatch(text::contains);
    }
    static boolean outside(String query) { return OUTSIDE.matcher(query).find(); }
    static boolean hasDate(String q) { return DATE.matcher(q).find(); }
    static boolean asksTime(String q) { return TIME.matcher(q).find(); }
    static boolean whole(String q) { return has(q,"整间","整室","整个实验室","整间房"); }

    static Optional<Intent> procedural(String q) {
        if (has(q,"作息时间","节次表","各节时间","节次时间","上下课时间","每节几分钟","每节多长","一节多长","一节几分钟","几点上课","课时表")
                || q.matches(".*第[0-9一二三四五六七八九十两]{1,2}节(课)?(是|从|在)?几点.*")) return Optional.of(Intent.HOURS);
        if (has(q,"取消","退订","撤销")) return Optional.of(Intent.CANCEL);
        if (has(q,"改期","改签","改时间","修改预约")) return Optional.of(Intent.MOVE);
        if (has(q,"冲突","不能预约","不能约","约不了","被占","重叠","互斥","抢占","抢约","没抢到"))
            return Optional.of(Intent.CONFLICT);
        if (has(q,"站内信","消息","通知","未读")) return Optional.of(Intent.NOTICE);
        if (has(q,"我的预约","本人预约","我的订单","预约记录","历史预约","订单记录","我约了"))
            return Optional.of(Intent.MINE);
        if (has(q,"注册","登录","权限","实名","账号","账户","停用账号")) return Optional.of(Intent.ACCOUNT);
        if (has(q,"利用率","预约统计","调配算法","调配推演","最优调配","统计报表","怎么排序","推荐依据","推荐原理"))
            return Optional.of(Intent.REPORT);
        if (has(q,"怎么预约","如何预约","如何找空档","预约流程","预约规则","预约步骤","导入课表","课表导入","怎么操作"))
            return Optional.of(Intent.GUIDE);
        return Optional.empty();
    }

    static Signals signals(String q, boolean targetKnown, boolean hasDevice, boolean hasContext) {
        var equipment=new ArrayList<String>();
        if (!hasDevice && !whole(q)) FEATURES.forEach((name,keys)->{
            if (keys.stream().anyMatch(q::contains)) equipment.add(name);
        });
        boolean resource=targetKnown || !equipment.isEmpty() || has(q,"设备","实验室","课程","仪器","整室",
                "工位","房间","手册","资料","管理办法","预约","可约","开放时间","课表");
        boolean followup=hasContext && (has(q,"它","这间","这里","这台","这门","这份","哪儿","在哪","哪里","换到","上午呢","下午呢","那天",
                "换成","那就","还有","规定","位置","怎么用","有什么","清单","下一个","最早","注意","晚点","规则")
                || hasDate(q) || asksTime(q));
        var options=new LinkedHashSet<Intent>();
        var direct=procedural(q);
        if (direct.isPresent()) options.add(direct.get());
        else if (resource || followup || (asksTime(q) && hasDate(q))) {
            boolean manual=has(q,"手册","资料","怎么用","步骤","说明","操作指南","使用方法","上机","校准","防静电");
            boolean rules=has(q,"规定","办法","注意","管理","规则","制度","离场","须知","要求");
            boolean time=asksTime(q) || hasDate(q) || has(q,"开放时间","可约","有位置");
            if (rules) options.add(Intent.RULES);
            if (manual) options.add(Intent.MANUAL);
            if (time) options.add(Intent.TIME);
            if (options.isEmpty() || has(q,"在哪","位置","哪些","清单","地点","怎么走","支持","用途"))
                options.add(Intent.RESOURCE);
        }
        List<String> tokens=VOCABULARY.stream().filter(q::contains)
                .toList();
        return new Signals(tokens,List.copyOf(options),List.copyOf(equipment));
    }

    static Pick fallback(Signals signals) {
        if (signals.options().isEmpty()) throw new IllegalArgumentException("No eligible intent");
        String selected=signals.equipment().size()==1?signals.equipment().get(0):"";
        if (signals.equipment().size()>1) {
            List<String> words=signals.words();
            if (signals.equipment().contains("数字示波器")) {
                if (words.contains("产生")||words.contains("生成")) selected="函数发生器";
                else if (words.contains("观察") || words.contains("测量") || words.contains("显示") || words.contains("看")
                        || words.contains("采集") || words.contains("捕获")) selected="数字示波器";
            }
            if (signals.equipment().contains("数字万用表")) {
                if (words.contains("测量")) selected="数字万用表";
                else if (words.contains("稳压")) selected="可编程电源";
            }
        }
        if (!signals.equipment().contains(selected)) selected="";
        return new Pick(signals.options().get(0),selected);
    }
}
