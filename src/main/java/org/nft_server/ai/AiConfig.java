package org.nft_server.ai;

/**
 * AI 后端配置。由 config.yml 的 ai 段填充(见 {@link org.nft_server.cli.AppConfig})。
 */
public class AiConfig {

    /** 是否启用 AI 分析。 */
    public boolean enabled = true;

    /** 后端模式:http(纯 Java 调 OpenAI 兼容 API,默认) | mock(本地模拟)。 */
    public String mode = "http";

    /** OpenAI 兼容 API 基址,如 https://api.openai.com/v1 。 */
    public String apiBase = "https://api.openai.com/v1";

    /** 模型名。 */
    public String model = "gpt-4o-mini";

    /** API Key。config.yml 留空时回退环境变量 OPENAI_API_KEY。 */
    public String apiKey = "";

    /** 每批发送的请求数,用于控制成本与限流。 */
    public int batchSize = 8;

    /** 单次 API 调用的超时(秒)。 */
    public int timeoutSeconds = 120;

    /**
     * 透传给后端的额外请求参数(原样进入请求体 payload)。
     * 例如 DeepSeek V4: {"reasoning_effort":"high","thinking":{"type":"enabled"}}。
     * 由 config.yml 的 ai.extra_params 提供,不写死以兼容各后端。
     */
    public java.util.Map<String, Object> extraParams = new java.util.LinkedHashMap<>();

    /** 是否走真实 API(http 模式);否则用 mock 本地模拟。 */
    public boolean isHttp() {
        return "http".equalsIgnoreCase(mode) || "python".equalsIgnoreCase(mode);
    }
}
