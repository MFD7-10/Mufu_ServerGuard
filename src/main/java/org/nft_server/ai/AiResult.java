package org.nft_server.ai;

import org.nft_server.model.RiskLevel;

/**
 * AI 分析结果。
 */
public class AiResult {

    public final String target;
    public final RiskLevel risk;
    public final String verdict;      // 简短结论,如 "疑似未授权提权后门"
    public final String explanation;  // 详细解释

    public AiResult(String target, RiskLevel risk, String verdict, String explanation) {
        this.target = target;
        this.risk = risk;
        this.verdict = verdict;
        this.explanation = explanation;
    }
}
