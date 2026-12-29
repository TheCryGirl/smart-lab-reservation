package lab;

import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Private backend-only configuration. Never an endpoint, DTO, database row or static resource. */
@Component
final class AssistantSettings {
    private static final Set<String> EFFORTS = Set.of("auto","none","minimal","low","medium","high","xhigh","max");
    private final Path file;
    AssistantSettings(@Value("${lab.ai.file:}") String name) {
        file = !name.isBlank() ? Path.of(name)
                : Files.isDirectory(Path.of("backend")) ? Path.of("backend/config/assistant.properties")
                : Path.of("config/assistant.properties");
    }

    record Saved(String url, String model, String effort, String key) {
        @Override public String toString() { return "[private assistant settings]"; }
    }

    static boolean loopback(String host) {
        return Set.of("127.0.0.1", "localhost", "[::1]", "::1").contains(host.toLowerCase(Locale.ROOT));
    }

    static String endpoint(String raw) {
        URI uri = URI.create(raw.strip());
        String host = uri.getHost();
        String scheme = uri.getScheme();
        if (host == null || scheme == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null
                || uri.getFragment() != null || uri.getPort() == 0 || uri.getPort() > 65535
                || !("https".equalsIgnoreCase(scheme)
                     || ("http".equalsIgnoreCase(scheme) && loopback(host))))
            throw new IllegalArgumentException("Invalid service address");
        String path = uri.getRawPath().replaceAll("/+$", "");
        if (!path.matches("[A-Za-z0-9._~/-]*") || path.contains("..") || path.contains("//"))
            throw new IllegalArgumentException("Invalid service path");
        if (path.isEmpty()) path = "/v1";
        if (!path.endsWith("/chat/completions") && !path.endsWith("/responses")) path += "/chat/completions";
        return scheme.toLowerCase(Locale.ROOT) + "://" + uri.getRawAuthority() + path;
    }

    private static String get(Properties properties, String name, String fallback) {
        String override = System.getenv("LAB_AI_" + name.toUpperCase(Locale.ROOT));
        return (override == null ? properties.getProperty(name, fallback) : override).strip();
    }

    Optional<Saved> current() {
        try {
            Properties p = new Properties();
            if (Files.isRegularFile(file)) {
                if (Files.size(file) > 32768) return Optional.empty();
                String source = Files.readString(file, StandardCharsets.UTF_8);
                p.load(new StringReader(source.replaceFirst("^\uFEFF","")));
            }
            if (!"true".equalsIgnoreCase(get(p,"enabled","false"))) return Optional.empty();
            String url = endpoint(get(p,"url",""));
            String model = get(p,"model","");
            String effort = get(p,"effort","auto").toLowerCase(Locale.ROOT);
            String key = get(p,"key","");
            if (url.length() > 512 || !EFFORTS.contains(effort) || model.isEmpty() || model.length() > 150
                    || !model.matches("[\\p{L}\\p{N}_.:/@+\\-]+") || !key.matches("[!-~]{0,4096}")
                    || (key.isBlank() && !loopback(URI.create(url).getHost()))) return Optional.empty();
            return Optional.of(new Saved(url, model, effort, key));
        } catch (IOException | IllegalArgumentException ex) {
            return Optional.empty();
        }
    }
}
