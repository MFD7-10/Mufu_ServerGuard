package org.nft_server.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 单个 JAR 的扫描报告聚合体:静态发现 + 方法特征 + AI 评价。
 */
public class ScanReport {

    private final String jarPath;
    private int classCount;
    private int methodCount;

    private final List<Finding> findings = new ArrayList<>();
    private final List<MethodFeature> features = new ArrayList<>();
    private final List<AiEvaluation> aiEvaluations = new ArrayList<>();

    /** 扫描过程中的非致命错误(如个别类解析失败)。 */
    private final List<String> errors = new ArrayList<>();

    public ScanReport(String jarPath) {
        this.jarPath = jarPath;
    }

    /**
     * 一条 AI 评价结果,关联到某个方法。
     */
    public static class AiEvaluation {
        public String target;      // 类#方法 定位
        public RiskLevel risk;     // AI 给出的风险等级
        public String verdict;     // 简短结论
        public String explanation; // 详细解释

        public AiEvaluation(String target, RiskLevel risk, String verdict, String explanation) {
            this.target = target;
            this.risk = risk;
            this.verdict = verdict;
            this.explanation = explanation;
        }
    }

    public void addFinding(Finding f) {
        findings.add(f);
    }

    public void addFeature(MethodFeature f) {
        features.add(f);
    }

    public void addAiEvaluation(AiEvaluation e) {
        aiEvaluations.add(e);
    }

    public void addError(String e) {
        errors.add(e);
    }

    /** 报告内最高风险等级,用于总体裁决。 */
    public RiskLevel highestRisk() {
        RiskLevel max = RiskLevel.INFO;
        for (Finding f : findings) {
            max = max.max(f.getRisk());
        }
        for (AiEvaluation e : aiEvaluations) {
            if (e.risk != null) {
                max = max.max(e.risk);
            }
        }
        return max;
    }

    public String getJarPath() {
        return jarPath;
    }

    public int getClassCount() {
        return classCount;
    }

    public void setClassCount(int classCount) {
        this.classCount = classCount;
    }

    public int getMethodCount() {
        return methodCount;
    }

    public void setMethodCount(int methodCount) {
        this.methodCount = methodCount;
    }

    public List<Finding> getFindings() {
        return findings;
    }

    public List<MethodFeature> getFeatures() {
        return features;
    }

    public List<AiEvaluation> getAiEvaluations() {
        return aiEvaluations;
    }

    public List<String> getErrors() {
        return errors;
    }
}
