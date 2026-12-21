package com.a3.multi_agent_backend.agent.credential;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * DeepSeek 兼容端点的连接测试：先匹配目录中的实际 ID，再用该 ID 验证生成权限。
 * URL 规则与 DeepSeekModelGateway 一致：HTTPS，或本机回环 HTTP；失败一律映射为固定类别。
 */
@Component
public class DeepSeekModelProbe implements ModelProbe {
    private static final String MODELS_PATH = "/models";
    private static final Duration TIMEOUT = Duration.ofSeconds(8);
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private final String defaultBaseUrl;
    private final ObjectMapper json;

    public DeepSeekModelProbe(@Value("${model.deepseek.base-url:https://api.deepseek.com}") String defaultBaseUrl,
                             ObjectMapper json) {
        this.defaultBaseUrl = defaultBaseUrl;
        this.json = json;
    }

    @Override
    public ProbeResult probe(String baseUrl, String apiKey, String model) {
        URI endpoint = endpoint(baseUrl);
        if (endpoint == null || apiKey == null || apiKey.isBlank()) {
            return new ProbeResult(ProbeResult.INVALID_RESPONSE, 0);
        }
        long started = System.nanoTime();
        try {
            return new ProbeResult(verify(endpoint, apiKey.strip(), model), elapsed(started));
        } catch (HttpTimeoutException timeout) {
            return new ProbeResult(ProbeResult.TIMEOUT, elapsed(started));
        } catch (ConnectException | UnknownHostException unreachable) {
            return new ProbeResult(ProbeResult.UNREACHABLE, elapsed(started));
        } catch (com.fasterxml.jackson.core.JsonProcessingException malformed) {
            return new ProbeResult(ProbeResult.INVALID_RESPONSE, elapsed(started));
        } catch (IOException broken) {
            return new ProbeResult(ProbeResult.UNREACHABLE, elapsed(started));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return new ProbeResult(ProbeResult.TIMEOUT, elapsed(started));
        } catch (RuntimeException malformed) {
            return new ProbeResult(ProbeResult.INVALID_RESPONSE, elapsed(started));
        }
    }

    private String verify(URI endpoint, String key, String model) throws IOException, InterruptedException {
        var directory = http.send(request(endpoint, key).GET().build(), HttpResponse.BodyHandlers.ofString());
        if (directory.statusCode() != 200) return failure(directory, false);
        JsonNode rows = json.readTree(directory.body()).path("data");
        if (!rows.isArray()) return ProbeResult.INVALID_RESPONSE;
        boolean listed = false;
        for (JsonNode row : rows) {
            if (row.path("id").asText().equals(model)) { listed = true; break; }
        }
        if (!listed) return ProbeResult.MODEL_UNAVAILABLE;

        URI completion = URI.create(endpoint.toString().substring(0, endpoint.toString().length() - MODELS_PATH.length())
                + "/chat/completions");
        String payload = json.writeValueAsString(Map.of("model", model, "stream", false, "max_tokens", 4,
                "thinking", Map.of("type", "disabled"), "messages", List.of(Map.of("role", "user", "content", "Reply OK."))));
        var response = http.send(request(completion, key).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload)).build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) return failure(response, true);
        JsonNode message = json.readTree(response.body()).path("choices").path(0).path("message");
        return message.path("content").isTextual() && !message.path("content").asText().isBlank()
                ? ProbeResult.VERIFIED : ProbeResult.INVALID_RESPONSE;
    }

    private HttpRequest.Builder request(URI uri, String key) {
        return HttpRequest.newBuilder(uri).timeout(TIMEOUT).header("Authorization", "Bearer " + key)
                .header("Accept", "application/json");
    }

    private String failure(HttpResponse<String> response, boolean completion) {
        if (completion && modelFailure(response.statusCode(), response.body())) return ProbeResult.MODEL_UNAVAILABLE;
        return switch (response.statusCode()) {
            case 401, 403 -> ProbeResult.UNAUTHORIZED;
            case 429 -> ProbeResult.RATE_LIMITED;
            case 408, 504 -> ProbeResult.TIMEOUT;
            default -> ProbeResult.PROVIDER_ERROR;
        };
    }

    public static boolean modelFailure(int status, String body) {
        if (status == 404) return true;
        if (status != 400 && status != 403 && status != 422) return false;
        String error = body == null ? "" : body.toLowerCase(java.util.Locale.ROOT);
        return error.contains("model_not_found") || error.contains("model_not_available") || error.contains("model_not_supported")
                || error.contains("model does not exist") || error.contains("invalid model") || error.contains("model not found")
                || error.contains("model is not supported") || error.contains("model is not available");
    }

    private URI endpoint(String baseUrl) {
        String candidate = baseUrl == null || baseUrl.isBlank() ? defaultBaseUrl : baseUrl.strip();
        try {
            String trimmed = candidate.replaceAll("/+$", "");
            URI uri = URI.create(trimmed.endsWith(MODELS_PATH) ? trimmed : trimmed + MODELS_PATH);
            boolean localHttp = "http".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                    && Set.of("localhost", "127.0.0.1", "[::1]").contains(uri.getHost());
            if (uri.getHost() != null && uri.getRawUserInfo() == null && uri.getRawQuery() == null
                    && uri.getRawFragment() == null
                    && ("https".equalsIgnoreCase(uri.getScheme()) || localHttp)) {
                return uri;
            }
        } catch (IllegalArgumentException ignored) {
            // 不把配置值带进异常信息。
        }
        return null;
    }

    private static long elapsed(long started) {
        return Math.max(0, (System.nanoTime() - started) / 1_000_000);
    }
}
