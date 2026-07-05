package org.nft_server.report;

import org.nft_server.model.Finding;
import org.nft_server.model.RiskLevel;
import org.nft_server.model.ScanReport;

import java.util.Comparator;
import java.util.List;

/**
 * 控制台报告。按风险从高到低排序输出静态发现与 AI 评价。
 */
public class ConsoleReporter {

    private static final String LINE = "────────────────────────────────────────────────────────";

    public void print(ScanReport report) {
        RiskLevel top = report.highestRisk();
        System.out.println();
        System.out.println(Ansi.cyan("══════════════════════════════════════════════════════════"));
        System.out.println(Ansi.bold("  Mufu_ServerGuard 扫描报告"));
        System.out.println(Ansi.cyan("══════════════════════════════════════════════════════════"));
        System.out.println("  目标    : " + report.getJarPath());
        System.out.println("  类/方法 : " + report.getClassCount() + " 个类,"
                + report.getMethodCount() + " 个方法");
        System.out.println("  总体裁决: " + Ansi.risk(top, " " + top.label() + " ") + "  " + banner(top));
        System.out.println(LINE);

        List<Finding> findings = report.getFindings();
        findings.sort(Comparator.comparingInt((Finding f) -> f.getRisk().weight()).reversed());

        if (findings.isEmpty()) {
            System.out.println("  " + Ansi.green("静态分析:未发现可疑点"));
        } else {
            System.out.println("  静态分析:共 " + Ansi.bold(String.valueOf(findings.size())) + " 条发现");
            for (Finding f : findings) {
                String tag = Ansi.risk(f.getRisk(), " " + f.getRisk().label() + " ");
                System.out.println("  " + tag + " " + Ansi.bold(f.categoryLabel())
                        + "  " + Ansi.dim(f.location()));
                System.out.println("      " + f.getEvidence());
            }
        }

        System.out.println(LINE);
        List<ScanReport.AiEvaluation> ai = report.getAiEvaluations();
        if (ai.isEmpty()) {
            System.out.println("  " + Ansi.dim("AI 研判:未启用或无目标"));
        } else {
            System.out.println("  AI 研判:共 " + ai.size() + " 条评价");
            ai.sort(Comparator.comparingInt((ScanReport.AiEvaluation e) ->
                    e.risk == null ? 0 : e.risk.weight()).reversed());
            for (ScanReport.AiEvaluation e : ai) {
                RiskLevel r = e.risk == null ? RiskLevel.INFO : e.risk;
                System.out.println("  " + Ansi.risk(r, " " + r.label() + " ") + " " + Ansi.dim(e.target));
                System.out.println("      结论:" + e.verdict);
                System.out.println("      " + Ansi.dim("解释:" + e.explanation));
            }
        }

        if (!report.getErrors().isEmpty()) {
            System.out.println(LINE);
            System.out.println("  " + Ansi.paint("警告:扫描中有 " + report.getErrors().size()
                    + " 处非致命错误", Ansi.YELLOW));
            for (String err : report.getErrors()) {
                System.out.println("    - " + Ansi.dim(err));
            }
        }
        System.out.println(Ansi.cyan("══════════════════════════════════════════════════════════"));
    }

    private String banner(RiskLevel risk) {
        return switch (risk) {
            case CRITICAL -> "极可能含后门,强烈建议不要使用";
            case HIGH -> "存在高危行为,需人工审计";
            case MEDIUM -> "存在敏感操作,建议复核";
            case LOW -> "轻微关注点";
            case INFO -> "未见明显风险";
        };
    }
}
