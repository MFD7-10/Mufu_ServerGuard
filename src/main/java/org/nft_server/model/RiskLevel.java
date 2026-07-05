package org.nft_server.model;

/**
 * 风险等级。数值越大越严重,用于排序与汇总。
 */
public enum RiskLevel {
    INFO(0, "信息"),
    LOW(1, "低危"),
    MEDIUM(2, "中危"),
    HIGH(3, "高危"),
    CRITICAL(4, "严重");

    private final int weight;
    private final String label;

    RiskLevel(int weight, String label) {
        this.weight = weight;
        this.label = label;
    }

    public int weight() {
        return weight;
    }

    /** 中文标签,用于报告展示。 */
    public String label() {
        return label;
    }

    /** 取两个等级中较严重者。 */
    public RiskLevel max(RiskLevel other) {
        return this.weight >= other.weight ? this : other;
    }
}
