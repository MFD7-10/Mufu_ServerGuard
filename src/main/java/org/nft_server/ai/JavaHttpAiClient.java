package org.nft_server.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.nft_server.model.RiskLevel;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * 纯 Java 的 OpenAI 兼容 AI 后端。用 JDK 内置 {@link HttpClient} 直接调用
 * chat/completions,<b>无需 Python 环境</b>,使工具成为真正自包含的单 jar。
 *
 * 兼容 OpenAI / DeepSeek / 通义 / 本地 vLLM / Ollama(OpenAI 兼容模式)等。
 * 逐条请求(便于单条失败降级),整体仍受 batchSize 影响调用节奏。
 *
 * 安全说明:只发送结构化行为特征文本,绝不外传原始字节码;API Key 从配置/环境变量读取。
 */
public class JavaHttpAiClient implements AiClient {

    private final AiConfig config;
    private final HttpClient http;

    public JavaHttpAiClient(AiConfig config) {
        this.config = config;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(Math.max(5, Math.min(config.timeoutSeconds, 30))))
                .build();
    }

    @Override
    public String backendName() {
        return "JavaHttp(" + config.model + " @ " + config.apiBase + ")";
    }

    @Override
    public List<AiResult> analyze(List<AiRequest> requests) {
        List<AiResult> all = new ArrayList<>(requests.size());
        for (AiRequest r : requests) {
            try {
                all.add(callOne(r));
            } catch (Exception e) {
                all.add(new AiResult(r.target, RiskLevel.INFO,
                        "AI 调用失败(降级)", "HTTP 后端异常: " + e.getMessage()));
            }
        }
        return all;
    }

    private AiResult callOne(AiRequest req) throws Exception {
        JsonObject payload = new JsonObject();
        payload.addProperty("model", config.model);
        payload.addProperty("temperature", 0);
        payload.addProperty("stream", false);

        JsonArray messages = new JsonArray();
        messages.add(message("system", PromptTemplates.SYSTEM_PROMPT));
        messages.add(message("user", req.prompt));
        payload.add("messages", messages);

        // 透传后端专属参数(如 DeepSeek V4 的 reasoning_effort / thinking)
        if (config.extraParams != null) {
            config.extraParams.forEach((k, v) -> payload.add(k,
                    new com.google.gson.Gson().toJsonTree(v)));
        }

        HttpRequest.Builder b = HttpRequest.newBuilder()
                .uri(URI.create(buildUrl(config.apiBase)))
                .timeout(Duration.ofSeconds(Math.max(10, config.timeoutSeconds)))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload.toString(), java.nio.charset.StandardCharsets.UTF_8));
        if (config.apiKey != null && !config.apiKey.isBlank()) {
            b.header("Authorization", "Bearer " + config.apiKey);
        }

        HttpResponse<String> resp = http.send(b.build(), HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));
        if (resp.statusCode() / 100 != 2) {
            throw new RuntimeException("HTTP " + resp.statusCode() + ": " + trim(resp.body()));
        }
        String content = extractContent(resp.body());
        return parseVerdict(req.target, content);
    }

    private JsonObject message(String role, String content) {
        JsonObject m = new JsonObject();
        m.addProperty("role", role);
        m.addProperty("content", content);
        return m;
    }

    /**
     * 构造 chat/completions 完整 URL。OpenAI 兼容后端 base_url 通常不含版本段,
     * 由 SDK 自动补 /v1;这里手写 HTTP 故补齐(已含 /vN 或 /chat/completions 则不重复)。
     */
    static String buildUrl(String apiBase) {
        String base = apiBase == null ? "" : apiBase.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (base.endsWith("/chat/completions")) {
            return base;
        }
        if (!base.matches(".*/v\\d+$")) {
            base = base + "/v1";
        }
        return base + "/chat/completions";
    }

    /** 从 chat/completions 响应体取 choices[0].message.content。 */
    private String extractContent(String body) {
        JsonObject root = JsonParser.parseString(body).getAsJsonObject();
        return root.getAsJsonArray("choices").get(0).getAsJsonObject()
                .getAsJsonObject("message").get("content").getAsString();
    }

    /** 从模型输出提取 JSON 裁决,容忍代码块包裹与多余文本。 */
    private AiResult parseVerdict(String target, String content) {
        String text = content == null ? "" : content.trim();
        if (text.startsWith("```")) {
            text = text.replaceAll("^```[a-zA-Z]*", "").replaceAll("```$", "").trim();
        }
        int s = text.indexOf('{'), e = text.lastIndexOf('}');
        if (s >= 0 && e > s) {
            text = text.substring(s, e + 1);
        }
        try {
            JsonObject o = JsonParser.parseString(text).getAsJsonObject();
            return new AiResult(target,
                    parseRisk(getStr(o, "risk", "INFO")),
                    getStr(o, "verdict", ""),
                    getStr(o, "explanation", ""));
        } catch (Exception ex) {
            // 模型没按 JSON 输出时,退化为把原文作为解释
            return new AiResult(target, RiskLevel.INFO, "AI 未返回结构化结论", trim(content));
        }
    }

    private String getStr(JsonObject o, String k, String def) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : def;
    }

    private RiskLevel parseRisk(String s) {
        try {
            return RiskLevel.valueOf(s.trim().toUpperCase());
        } catch (Exception e) {
            return RiskLevel.INFO;
        }
    }

    private String trim(String s) {
        if (s == null) return "";
        s = s.trim();
        return s.length() > 300 ? s.substring(0, 300) + "..." : s;
    }
}
