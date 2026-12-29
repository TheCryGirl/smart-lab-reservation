package lab;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.*;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.Flow.Subscription;
import org.springframework.stereotype.Component;

/** A constrained classifier. No free text, user identity or stored document may enter its request. */
@Component
final class AssistantGateway {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(AssistantGateway.class);
    private static final String RULES = """
            只根据给出的预约业务标签，从候选项选择最符合用户需求的一项。只输出一个 JSON 对象。
            恰好两个字段，intent 填 options 中的枚举，equipment 填 equipment 列表中的完整候选名或空字符串。
            TIME 为查空档，RESOURCE 为资源目录，MANUAL 为操作手册，RULES 为实验室规定。
            注意区分观察信号和产生信号、测量与供电。不能确定设备则输出空字符串。不要输出补充文字。
            """;
    private final ObjectMapper json;
    private final AssistantSettings settings;
    private final Semaphore active = new Semaphore(3);
    private final Map<Long,Long> last = new ConcurrentHashMap<>();
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(4)).followRedirects(HttpClient.Redirect.NEVER).build();

    AssistantGateway(ObjectMapper json, AssistantSettings settings) {
        this.json = json;
        this.settings = settings;
    }

    ObjectNode payload(AssistantSettings.Saved cfg, ReservationPolicy.Signals signals) throws IOException {
        String prompt = json.writeValueAsString(signals);
        var root = json.createObjectNode().put("model", cfg.model()).put("stream", false);
        boolean effort = !"auto".equals(cfg.effort());
        if (cfg.url().endsWith("/responses")) {
            root.put("store", false).put("instructions", RULES).put("input", prompt);
            if (effort) root.putObject("reasoning").put("effort", cfg.effort());
        } else {
            var messages = root.putArray("messages");
            messages.addObject().put("role", "system").put("content", RULES);
            messages.addObject().put("role", "user").put("content", prompt);
            if (effort) root.put("reasoning_effort", cfg.effort());
        }
        return root;
    }

    private static boolean allowedHost(URI endpoint) throws UnknownHostException {
        String host = endpoint.getHost();
        if (AssistantSettings.loopback(host)) return true;
        for (InetAddress ip : InetAddress.getAllByName(host)) {
            if (ip.isAnyLocalAddress() || ip.isLoopbackAddress() || ip.isLinkLocalAddress()
                    || ip.isSiteLocalAddress() || ip.isMulticastAddress()
                    || (ip instanceof Inet6Address && (ip.getAddress()[0] & 0xfe) == 0xfc)) return false;
        }
        return true;
    }

    private static final class Limited implements HttpResponse.BodySubscriber<byte[]> {
        private final HttpResponse.BodySubscriber<byte[]> bytes = HttpResponse.BodySubscribers.ofByteArray();
        private Subscription sub;
        private long size;
        public CompletionStage<byte[]> getBody() { return bytes.getBody(); }
        public void onSubscribe(Subscription sub) { this.sub=sub; bytes.onSubscribe(sub); }
        public void onNext(List<ByteBuffer> items) {
            for (ByteBuffer part : items) size+=part.remaining();
            if (size > 262144) { sub.cancel(); onError(new IOException("size limit")); }
            else bytes.onNext(items);
        }
        public void onError(Throwable err) { bytes.onError(err); }
        public void onComplete() { bytes.onComplete(); }
    }

    String extract(byte[] bytes) throws IOException {
        JsonNode response = json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).readTree(bytes);
        if (response == null || response.hasNonNull("error")) return "";
        String value = response.at("/choices/0/message/content").asText("");
        if (value.isBlank()) value = response.path("output_text").asText("");
        if (value.isBlank()) {
            var text = new StringBuilder();
            for (var item : response.path("output")) if ("message".equals(item.path("type").asText()))
                for (var part : item.path("content")) if ("output_text".equals(part.path("type").asText()))
                    text.append(part.path("text").asText(""));
            value = text.toString();
        }
        if (value.length()>300) return "";
        return value.strip();
    }

    // Reject prose, extra fields, duplicate keys and selections outside the locally constructed set.
    Optional<ReservationPolicy.Pick> validate(String value, ReservationPolicy.Signals choices) {
        try {
            var result = json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).readTree(value);
            if (result == null || !result.isObject() || result.size()!=2
                    || !result.path("intent").isTextual() || !result.path("equipment").isTextual()) return Optional.empty();
            var intent=ReservationPolicy.Intent.valueOf(result.path("intent").textValue());
            String name=result.path("equipment").textValue();
            if (!choices.options().contains(intent)
                    || (!name.isEmpty() && !choices.equipment().contains(name))) return Optional.empty();
            return Optional.of(new ReservationPolicy.Pick(intent, name));
        } catch (IOException | IllegalArgumentException ex) { return Optional.empty(); }
    }

    private synchronized boolean available(long account) {
        long now = System.nanoTime();
        if (last.containsKey(account) && now - last.get(account) < 2_000_000_000L) return false;
        if (last.size() >= 2048) {
            last.entrySet().removeIf(e -> now - e.getValue() >= 2_000_000_000L);
            if (last.size() >= 2048) return false;
        }
        last.put(account, now);
        return true;
    }

    Optional<ReservationPolicy.Pick> choose(long account, ReservationPolicy.Signals signals) {
        if (signals.options().isEmpty() || !Set.of(ReservationPolicy.Intent.RESOURCE,
                ReservationPolicy.Intent.TIME, ReservationPolicy.Intent.MANUAL, ReservationPolicy.Intent.RULES)
                .containsAll(signals.options())) return Optional.empty();
        if (signals.options().size() < 2 && signals.equipment().size() < 2) return Optional.empty();
        var config = settings.current();
        if (config.isEmpty() || !active.tryAcquire()) return Optional.empty();
        try {
            if (!available(account)) return Optional.empty();
            var cfg = config.get();
            URI target = URI.create(cfg.url());
            if (!allowedHost(target)) return fallbackEvent();
            var request = HttpRequest.newBuilder(target).timeout(Duration.ofSeconds(18))
                    .header("Content-Type", "application/json; charset=utf-8")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(payload(cfg,signals))));
            if (!cfg.key().isBlank()) request.header("Authorization","Bearer " + cfg.key());
            var pending = client.sendAsync(request.build(), info -> new Limited());
            try {
                var result = pending.get(19, TimeUnit.SECONDS);
                if (result.statusCode()/100 != 2) return fallbackEvent();
                var checked = validate(extract(result.body()),signals);
                if (checked.isEmpty()) return fallbackEvent();
                LOG.info("RESERVATION_ROUTER accepted");
                return checked;
            } finally { if (!pending.isDone()) pending.cancel(true); }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (IOException | ExecutionException | TimeoutException | RuntimeException ex) {
            // Never expose provider errors, prompts or credentials in HTTP responses or application logs.
        } finally { active.release(); }
        return fallbackEvent();
    }

    private static Optional<ReservationPolicy.Pick> fallbackEvent() {
        LOG.info("RESERVATION_ROUTER local_fallback");
        return Optional.empty();
    }
}
