package lab;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;
import static lab.ReservationPolicy.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** In-memory fixtures only. No provider, credential or live database is needed. */
class ReservationAssistantTest {
    private final ObjectMapper json = new ObjectMapper().registerModule(new JavaTimeModule());
    private final Auth.User student = new Auth.User(1,"demo","样例","STUDENT",true,true);
    private final CatalogReader reader = mock(CatalogReader.class);
    private final AllocationService service = mock(AllocationService.class);
    private final AssistantGateway classifier = mock(AssistantGateway.class);
    private final ReservationAssistant assistant = new ReservationAssistant(reader,service,classifier);
    private final Catalog data = new Catalog(
            List.of(new Catalog.Lab(2L,"B201","电子实验室","二楼","电子实验")),
            List.of(new Catalog.Device(7L,"D07",2L,"数字示波器","波形观测"),
                    new Catalog.Device(8L,"D08",2L,"函数发生器","信号生成")),
            List.of(new Catalog.Course(2L,"K02","数字电路实验","",List.of(2L))),
            List.of(new Catalog.Material(3L,2L,"MANUAL","示波器操作手册","参照教师要求使用"),
                    new Catalog.Material(4L,2L,"RULE","电子实验室管理办法","离场清点")));

    private ReservationAssistant.Reply ask(String text, ReservationAssistant.Focus focus) {
        return assistant.answer(student,new ReservationAssistant.Request(text,focus));
    }
    @Test void scopeAndStaticInstructionsDoNotNeedAProvider() {
        when(reader.catalog()).thenReturn(data);
        assertTrue(ask("请介绍中国文学",null).answer().contains("只能协助"));
        assertTrue(ask("什么是提示词？",null).page().isEmpty());
        assertEquals("bookings",ask("怎么取消预约？",null).page());
        assertEquals("messages",ask("如何看站内信？",null).page());
        assertThrows(Problem.class,()->ask("时".repeat(241),null));
        assertThrows(Problem.class,()->ask(" ",null));
        verifyNoInteractions(service,classifier);
    }
    @Test void directoryThenManualAndTimeUseOnlyValidatedResourceIds() {
        when(reader.catalog()).thenReturn(data);
        var here=ask("D07 在哪？",null);
        assertTrue(here.answer().contains("B201"));
        var manual=ask("它的手册",here.focus());
        assertEquals("示波器操作手册",manual.sources().get(0).title());
        var rule=ask("这间实验室的规定",manual.focus());
        assertEquals("管理办法",rule.sources().get(0).kind());
        when(service.suggest(eq(student),any())).thenReturn(
                new AllocationService.Choices(List.of(),0,Map.of("设备停用",1),0,null));
        var first=ask("明天下午帮我约它两节",rule.focus());
        assertEquals(7L,first.draft().device_id());
        assertTrue(first.answer().contains("设备停用"));
        var follow=ask("换成后天呢？",first.focus());
        assertEquals(first.draft().day().plusDays(1),follow.draft().day());
        assertEquals(5,follow.draft().first());
        assertEquals(8,follow.draft().last());
        assertEquals(2,follow.draft().length());
        assertEquals("EARLIEST",ask("最早可约",follow.focus()).draft().priority());
        assertEquals("catalog",ask("D99 在哪？",null).page());
        assertNull(ask("D07 和 D08 都要",null).draft());
        assertNull(ask("明天第十一节用 D07",null).draft());
        verify(service,times(3)).suggest(eq(student),any());
    }
    @Test void noBookingWithoutPermissionOrWhenContextIsInvalid() {
        when(reader.catalog()).thenReturn(data);
        var restricted=new Auth.User(2,"sample","示例","TEACHER",false,true);
        var answer=assistant.answer(restricted,new ReservationAssistant.Request("明天用 D07 两节",null));
        assertNull(answer.draft());
        assertTrue(answer.slots().isEmpty());
        var invalid=new BookingIntent.Window(LocalDate.now(),1,1,2,1,"UNKNOWN");
        var reply=ask("换成明天",new ReservationAssistant.Focus(0,2,7,0,invalid));
        assertEquals(ReservationAssistant.Focus.EMPTY,reply.focus());
        verifyNoInteractions(service);
    }
    @Test void enumOnlyContractAndNoEcho() throws Exception {
        var adapter=new AssistantGateway(json,new AssistantSettings("not-used.properties"));
        var labels=signals("示例文本 观察波形需要哪种设备",false,false,false);
        assertEquals("数字示波器",fallback(labels).equipment());
        var cfg=new AssistantSettings.Saved("https://example.invalid/v1/chat/completions","demo","high","");
        var body=adapter.payload(cfg,labels);
        assertFalse(body.toString().contains("示例文本"));
        assertEquals("high",body.get("reasoning_effort").asText());
        var msg=body.at("/messages/1/content").textValue();
        assertEquals(json.valueToTree(labels),json.readTree(msg));
        var responses=new AssistantSettings.Saved("https://example.invalid/v1/responses","demo","auto","");
        assertFalse(adapter.payload(responses,labels).has("reasoning"));
        assertThrows(IllegalArgumentException.class,
                ()->new Signals(List.of("自由文本"),List.of(Intent.RESOURCE),List.of()));
        String ok="{\"intent\":\"RESOURCE\",\"equipment\":\"数字示波器\"}";
        assertTrue(adapter.validate(ok,labels).isPresent());
        for (String wrong : List.of(ok+ok, "附加文字"+ok, ok.replace("RESOURCE","TIME"),
                ok.replace("数字示波器","其他"),ok.replace("}",",\"other\":1}"),
                ok.replace("}",",\"intent\":\"RESOURCE\"}"), "{}"))
            assertTrue(adapter.validate(wrong,labels).isEmpty());
        assertEquals(ok,adapter.extract(json.writeValueAsBytes(Map.of("output_text",ok))));
        assertEquals("",adapter.extract(json.writeValueAsBytes(Map.of("error","service unavailable"))));
        assertEquals("该字段请在资源目录核对",ReservationAssistant.safe("外部链接 https://example.invalid/"));
    }
    @Test void promptEnvelopeIsBoundedAndClosed() {
        var api=new ReservationAssistantApi(null,assistant,json);
        String simple="{\"question\":\"怎么预约？\",\"focus\":null}";
        assertEquals("怎么预约？",api.parse(simple.getBytes(StandardCharsets.UTF_8)).question());
        for (String wrong : List.of("null", simple+simple, simple.replace("}",",\"extra\":true}"),
                simple.replace("}",",\"focus\":null}")," ".repeat(4097)))
            assertThrows(Problem.class,()->api.parse(wrong.getBytes(StandardCharsets.UTF_8)));
        assertEquals("http://127.0.0.1:18129/v1/chat/completions",
                AssistantSettings.endpoint("http://127.0.0.1:18129/v1/"));
        assertEquals("https://example.invalid/v1/responses",
                AssistantSettings.endpoint("https://example.invalid/v1/responses"));
        assertThrows(IllegalArgumentException.class,()->AssistantSettings.endpoint("http://example.invalid"));
    }
    @Test void dateAndDurationHaveExplicitLimits() {
        LocalDate base=LocalDate.of(2030,12,31);
        var criteria=BookingIntent.parse("1月2日 B201 D07 第5到6节",data,base);
        assertEquals(base.plusDays(2),criteria.day());
        assertEquals(2,criteria.length());
        assertThrows(Problem.class,()->BookingIntent.parse("明天和后天约 D07",data,base));
        assertThrows(Problem.class,()->BookingIntent.parse("明天 D07 第九节连续三节",data,base));
        assertThrows(Problem.class,()->BookingIntent.parse("明天 D07 下午一点",data,base));
    }
}
