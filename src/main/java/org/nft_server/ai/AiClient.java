package org.nft_server.ai;

import java.util.List;

/**
 * AI 分析后端抽象。实现可为本地模拟({@link MockAiClient})或
 * 通过 JDK HttpClient 调用 OpenAI 兼容 API 的真实后端({@link JavaHttpAiClient})。
 *
 * 采用批量接口以便复用连接、合并请求、降低 API 成本。
 */
public interface AiClient {

    /**
     * 批量分析。实现应保证返回结果与输入一一对应(按 target 关联),
     * 单条失败时应返回一个降级结果而非抛出,避免中断整体扫描。
     */
    List<AiResult> analyze(List<AiRequest> requests);

    /** 后端名称,用于报告标注结果来源。 */
    String backendName();
}
