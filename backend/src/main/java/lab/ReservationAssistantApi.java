package lab;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/assistant")
public class ReservationAssistantApi {
    private static final int MAX_BYTES = 4096;
    private final Auth auth;
    private final ReservationAssistant assistant;
    private final ObjectReader input;

    public ReservationAssistantApi(Auth auth, ReservationAssistant assistant, ObjectMapper mapper) {
        this.auth = auth;
        this.assistant = assistant;
        this.input = mapper.readerFor(ReservationAssistant.Request.class)
                .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .without(DeserializationFeature.ACCEPT_FLOAT_AS_INT);
    }

    // This endpoint accepts a single question and typed filters. No raw messages or role overrides.
    ReservationAssistant.Request parse(byte[] body) {
        if (body.length > MAX_BYTES) throw new Problem(400,"问题内容过长，请精简后再试");
        try {
            ReservationAssistant.Request request = input.readValue(body);
            if (request != null) return request;
        } catch (IOException ignored) {
            // Do not echo text, property names or parser diagnostics.
        }
        throw new Problem(400,"问题格式无效，请新建对话后重试");
    }

    @PostMapping(value="/ask", consumes="application/json")
    ResponseEntity<ReservationAssistant.Reply> ask(HttpServletRequest http) {
        var member = auth.member();
        byte[] body;
        try {
            body = http.getInputStream().readNBytes(MAX_BYTES + 1);
        } catch (IOException ex) {
            throw new Problem(400,"未能读取问题，请重试");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(assistant.answer(member,parse(body)));
    }
}
