package org.nft_server.report;

import org.nft_server.model.Finding;
import org.nft_server.model.RiskLevel;
import org.nft_server.model.ScanReport;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

/**
 * HTML 报告。自包含单文件,便于分享与归档。
 */
public class HtmlReporter {

    public String toHtml(ScanReport report) {
        StringBuilder sb = new StringBuilder();
        sb.append("<!DOCTYPE html><html lang=\"zh\"><head><meta charset=\"UTF-8\">");
        sb.append("<title>Mufu_ServerGuard 报告</title>");
        sb.append("<style>")
          .append("body{font-family:Segoe UI,Microsoft YaHei,sans-serif;margin:24px;color:#222}")
          .append("h1{font-size:20px}table{border-collapse:collapse;width:100%;margin:12px 0}")
          .append("th,td{border:1px solid #ddd;padding:6px 8px;font-size:13px;text-align:left}")
          .append("th{background:#f5f5f5}")
          .append(".CRITICAL{color:#fff;background:#8e0000;font-weight:bold;padding:2px 6px;border-radius:3px}")
          .append(".HIGH{color:#fff;background:#d9534f;padding:2px 6px;border-radius:3px}")
          .append(".MEDIUM{color:#222;background:#f0ad4e;padding:2px 6px;border-radius:3px}")
          .append(".LOW{color:#fff;background:#5bc0de;padding:2px 6px;border-radius:3px}")
          .append(".INFO{color:#fff;background:#777;padding:2px 6px;border-radius:3px}")
          .append(".meta{color:#666;font-size:13px}")
          .append("</style></head><body>");

        sb.append("<h1>Mufu_ServerGuard 扫描报告</h1>");
        sb.append("<p class=\"meta\">JAR: ").append(esc(report.getJarPath())).append("<br>")
          .append("类: ").append(report.getClassCount())
          .append(" | 方法: ").append(report.getMethodCount())
          .append(" | 总体裁决: <span class=\"").append(report.highestRisk().name()).append("\">")
          .append(report.highestRisk().label()).append("</span></p>");

        appendFindings(sb, report);
        appendAi(sb, report);

        sb.append("</body></html>");
        return sb.toString();
    }

    private void appendFindings(StringBuilder sb, ScanReport report) {
        sb.append("<h2>静态分析发现</h2>");
        if (report.getFindings().isEmpty()) {
            sb.append("<p>未发现可疑点。</p>");
            return;
        }
        report.getFindings().sort(
                Comparator.comparingInt((Finding f) -> f.getRisk().weight()).reversed());
        sb.append("<table><tr><th>风险</th><th>来源</th><th>类别</th>")
          .append("<th>位置</th><th>证据</th></tr>");
        for (Finding f : report.getFindings()) {
            sb.append("<tr><td><span class=\"").append(f.getRisk().name()).append("\">")
              .append(f.getRisk().label()).append("</span></td>")
              .append("<td>").append(sourceLabel(f.getSource())).append("</td>")
              .append("<td>").append(esc(f.categoryLabel())).append("</td>")
              .append("<td>").append(esc(f.location())).append("</td>")
              .append("<td>").append(esc(f.getEvidence())).append("</td></tr>");
        }
        sb.append("</table>");
    }

    /** 来源模块中文名。 */
    private String sourceLabel(Finding.Source s) {
        return switch (s) {
            case INJECT -> "行为分析";
            case SECMAN -> "资源访问";
            case MONITOR -> "运行时监控";
        };
    }

    private void appendAi(StringBuilder sb, ScanReport report) {
        sb.append("<h2>AI 分析评价</h2>");
        if (report.getAiEvaluations().isEmpty()) {
            sb.append("<p>未启用或无目标。</p>");
            return;
        }
        report.getAiEvaluations().sort(Comparator.comparingInt(
                (ScanReport.AiEvaluation e) -> e.risk == null ? 0 : e.risk.weight()).reversed());
        sb.append("<table><tr><th>风险</th><th>目标</th>")
          .append("<th>结论</th><th>解释</th></tr>");
        for (ScanReport.AiEvaluation e : report.getAiEvaluations()) {
            org.nft_server.model.RiskLevel rl = e.risk == null
                    ? org.nft_server.model.RiskLevel.INFO : e.risk;
            sb.append("<tr><td><span class=\"").append(rl.name()).append("\">").append(rl.label())
              .append("</span></td>")
              .append("<td>").append(esc(e.target)).append("</td>")
              .append("<td>").append(esc(e.verdict)).append("</td>")
              .append("<td>").append(esc(e.explanation)).append("</td></tr>");
        }
        sb.append("</table>");
    }

    public void write(ScanReport report, Path out) throws IOException {
        Files.writeString(out, toHtml(report), StandardCharsets.UTF_8);
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;");
    }
}
