package org.nft_server.core;

import org.nft_server.ai.AiClient;
import org.nft_server.ai.AiRequest;
import org.nft_server.ai.AiResult;
import org.nft_server.ai.JavaHttpAiClient;
import org.nft_server.ai.MockAiClient;
import org.nft_server.ai.PromptTemplates;
import org.nft_server.cli.AppConfig;
import org.nft_server.inject.InjectAnalyzer;
import org.nft_server.model.ScanReport;
import org.nft_server.monitor.NetEvent;
import org.nft_server.monitor.NetworkAggregator;
import org.nft_server.monitor.NetworkLogReader;
import org.nft_server.secman.SecManAnalyzer;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 扫描与监控的纯逻辑门面。CLI 与 GUI 共用,<b>不涉及 System.out / System.exit</b>:
 * 只返回数据或抛异常,输出与退出码由调用方决定。
 */
public class ScanService {

    private final AppConfig cfg;
    private final AiClient aiClient;

    public ScanService(AppConfig cfg) {
        this.cfg = cfg;
        this.aiClient = cfg.ai.isHttp() ? new JavaHttpAiClient(cfg.ai) : new MockAiClient();
    }

    /** 扫描单个 JAR(静态分析 + 可选 AI),返回报告。 */
    public ScanReport scanJar(String jarPath) throws Exception {
        ScanReport report = new ClassAnalyzer()
                .register(new InjectAnalyzer())
                .register(new SecManAnalyzer())
                .analyzeJar(jarPath);
        if (cfg.ai.enabled) {
            runAi(report);
        }
        return report;
    }

    /** 批量扫描,逐个报告;单个失败通过回调上报但不中断整体。 */
    public List<ScanReport> scanAll(List<String> jars, ProgressCallback cb) {
        List<ScanReport> reports = new ArrayList<>();
        int total = jars.size();
        for (int i = 0; i < total; i++) {
            String jar = jars.get(i);
            cb.onStart(jar, i, total);
            try {
                reports.add(scanJar(jar));
                cb.onDone(jar, i, total);
            } catch (Exception e) {
                cb.onError(jar, e);
            }
        }
        return reports;
    }

    /** 分析 Agent 采集的网络事件日志:读取 → 聚合归因 → 可选 AI。 */
    public ScanReport analyzeMonitorLog(Path logPath) throws Exception {
        List<NetEvent> events = new NetworkLogReader().read(logPath);
        ScanReport report = new ScanReport("[运行时监控] " + logPath);
        new NetworkAggregator(cfg.monitorAllowlist)
                .aggregate(events)
                .forEach(report::addFinding);
        if (cfg.ai.enabled) {
            runAi(report);
        }
        return report;
    }

    /** 对报告中的目标执行 AI 研判,结果并回报告。 */
    private void runAi(ScanReport report) {
        List<AiRequest> requests = PromptTemplates.buildRequests(report);
        if (requests.isEmpty()) {
            return;
        }
        List<AiResult> results = aiClient.analyze(requests);
        for (AiResult r : results) {
            report.addAiEvaluation(new ScanReport.AiEvaluation(
                    r.target, r.risk, r.verdict, r.explanation));
        }
    }
}
