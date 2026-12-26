package com.a3.multi_agent_backend.agent;

import com.a3.multi_agent_backend.common.BusinessException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/** Two independent, server-owned agent model configurations. Never exposes credentials. */
@Service
public class AgentModelClients {
    public enum Role { STAR, MATERIAL }
    public record Config(String baseUrl, String key, String model, String vision) {}
    private final ObjectMapper json;
    private final Config star, material;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(12)).build();
    private final Map<Role, AtomicLong> calls = Map.of(Role.STAR, new AtomicLong(), Role.MATERIAL, new AtomicLong());
    private final Set<Role> rejectedVision = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public AgentModelClients(ObjectMapper json,
            @Value("${model.deepseek.base-url:https://api.deepseek.com}") String starUrl,
            @Value("${model.deepseek.api-key:}") String starKey,
            @Value("${agent.native.deepseek.model:deepseek-flash}") String starModel,
            @Value("${agent.star.vision:auto}") String starVision,
            @Value("${agent.material.model.base-url:https://api.deepseek.com}") String materialUrl,
            @Value("${agent.material.model.api-key:}") String materialKey,
            @Value("${agent.material.model.name:deepseek-flash}") String materialModel,
            @Value("${agent.material.model.vision:auto}") String materialVision) {
        this.json=json;
        star=new Config(starUrl,starKey,starModel,starVision);
        material=new Config(materialUrl,materialKey,materialModel,materialVision);
    }
    public Config config(Role role) { return role==Role.STAR ? star : material; }
    public boolean configured(Role role) { return !config(role).key().isBlank(); }
    public boolean vision(Role role) {
        var c=config(role);
        if (!configured(role) || rejectedVision.contains(role)) return false;
        if (!c.vision().equalsIgnoreCase("auto")) return Boolean.parseBoolean(c.vision());
        String name=c.model().toLowerCase(Locale.ROOT);
        return name.equals("deepseek-flash") || name.startsWith("deepseek-v4.1-flash")
                || name.equals("deepseek-v4-flash") || name.equals("deepseek-v4-flash-vision-exp")
                || name.contains("qwen") && name.contains("vl") || name.startsWith("gpt-4o") || name.startsWith("gpt-4.1");
    }
    public Map<String,Object> capability(Role role) {
        return Map.of("configured",configured(role),"model",config(role).model(),"visionSupported",vision(role),
                "modelCalls",calls.get(role).get());
    }
    public String complete(Role role, String system, String user, List<String> images, boolean structured) {
        return send(role, system, user, images, structured, Duration.ofSeconds(55));
    }

    private String send(Role role, String system, String user, List<String> images, boolean structured, Duration timeout) {
        if (!configured(role)) throw new BusinessException(50310, role==Role.STAR ? "星图模型尚未配置，请联系部署者。" : "资料解析模型尚未配置，请联系部署者。");
        if (!images.isEmpty() && !vision(role)) throw new BusinessException(400, role==Role.STAR
                ? "当前星图模型不支持图片识别，请输入文字，或由部署者更换支持视觉的模型。"
                : "当前资料解析模型不支持 OCR，请部署者更换支持视觉的模型后重试。");
        try {
            var c=config(role);
            var request=json.createObjectNode().put("model",c.model()).put("max_tokens",4096).put("stream",false);
            request.putObject("thinking").put("type","disabled");
            if (structured) request.putObject("response_format").put("type","json_object");
            var messages=request.putArray("messages");
            messages.addObject().put("role","system").put("content",system);
            var message=messages.addObject().put("role","user");
            if (images.isEmpty()) message.put("content",user);
            else {
                var content=message.putArray("content");
                content.addObject().put("type","text").put("text",user);
                for (String image:images) content.addObject().put("type","image_url").putObject("image_url").put("url",image);
            }
            String base=c.baseUrl().replaceAll("/+$","");
            URI endpoint=URI.create(base.endsWith("/chat/completions") ? base : base+"/chat/completions");
            if (!Set.of("http","https").contains(endpoint.getScheme())) throw new IllegalArgumentException();
            String body = json.writeValueAsString(request);
            var response = ModelHttpRetry.exchange(timeout, () -> Thread.currentThread().isInterrupted(),
                    attempt -> exchange(role, endpoint, c.key(), body, attempt), AgentModelClients::retryableTransport);
            if (response.statusCode()!=200) {
                if (!images.isEmpty() && response.statusCode()==400 && response.body().toLowerCase(Locale.ROOT).matches("(?s).*(image|vision|multimodal).*(unsupported|not support|invalid).*")) rejectedVision.add(role);
                throw new BusinessException(502, "模型服务调用失败（HTTP "+response.statusCode()+"），请稍后重试或联系部署者。");
            }
            String text=json.readTree(response.body()).at("/choices/0/message/content").asText("").strip();
            if (text.isEmpty()) throw new BusinessException(502,"模型未返回有效内容，请重试。");
            return text;
        } catch (BusinessException e) { throw e; }
        catch (Exception e) {
            org.slf4j.LoggerFactory.getLogger(AgentModelClients.class).warn("Agent {} transport failure: {}",role,
                    e.getCause()==null?e.getClass().getSimpleName():e.getCause().getClass().getSimpleName());
            throw new BusinessException(502,"模型服务暂时不可用，请稍后重试。");
        }
    }
    private HttpResponse<String> exchange(Role role, URI endpoint, String key, String body, Duration timeout) {
        var request = HttpRequest.newBuilder(endpoint).timeout(timeout).header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + key).POST(HttpRequest.BodyPublishers.ofString(body)).build();
        try {
            calls.get(role).incrementAndGet();
            return http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (HttpTimeoutException e) {
            throw new TransportTimeout();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(503, "模型请求已中断，请重试。");
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    static boolean retryableTransport(RuntimeException failure) {
        if(failure instanceof TransportTimeout) return true;
        if(!(failure instanceof java.io.UncheckedIOException io)) return false;
        var cause=io.getCause();
        return !(cause instanceof javax.net.ssl.SSLException || cause instanceof java.net.ProtocolException
                ||cause instanceof java.net.UnknownHostException || cause instanceof java.io.InterruptedIOException);
    }

    private static final class TransportTimeout extends RuntimeException {}
    public JsonNode json(Role role,String system,String user,List<String> images) {
        String value=complete(role,system,user,images,true).replaceFirst("^```(?:json)?\\s*","").replaceFirst("\\s*```$","");
        try { return json.readTree(value); }
        catch (Exception e) { throw new BusinessException(502,"模型返回格式不正确，请重试。",Map.of("stage","invalidJson")); }
    }
    /** Decision attempts share the coordinator's original deadline. */
    public JsonNode decision(String system, String context, Duration remaining) {
        Duration timeout = remaining.compareTo(Duration.ofSeconds(20)) > 0 ? Duration.ofSeconds(20) : remaining;
        if (timeout.isNegative() || timeout.isZero()) throw new BusinessException(504, "画像分析超时，已填写信息会保留，请重试。");
        String value = send(Role.STAR, system, context, List.of(), true, timeout)
                .replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", "");
        try { return json.readTree(value); }
        catch (Exception invalid) { throw new BusinessException(502, "画像分析格式不完整，请重试。",Map.of("stage","decisionFormat")); }
    }
}
