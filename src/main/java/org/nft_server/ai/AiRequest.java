package org.nft_server.ai;

/**
 * 一次 AI 分析请求。对应一个分析目标(通常是一个方法或一组相关调用)。
 */
public class AiRequest {

    /** 目标定位,如 com/foo/Listener#onJoin。 */
    public final String target;
    /** 使用的模板标识(A=事件逻辑分析, B=API 调用序列分析)。 */
    public final String template;
    /** 已渲染好的完整提示词文本。 */
    public final String prompt;

    public AiRequest(String target, String template, String prompt) {
        this.target = target;
        this.template = template;
        this.prompt = prompt;
    }
}
