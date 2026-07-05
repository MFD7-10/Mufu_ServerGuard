package org.nft_server;

import org.nft_server.cli.AppConfig;
import org.nft_server.core.ScanService;
import org.nft_server.gui.MainWindow;
import org.nft_server.model.ScanReport;
import org.nft_server.report.ConsoleReporter;
import org.nft_server.report.HtmlReporter;
import org.nft_server.report.JsonReporter;

import java.nio.file.Path;
import java.util.List;

/**
 * Mufu_ServerGuard 命令行入口。
 *
 * 所有配置来自 config.yml(见项目根目录)。命令行只接收可选的额外 JAR 路径,
 * 会追加到 config.yml 的 scan.jars 之后。
 *
 * 用法:
 *   java -jar Mufu_ServerGuard.jar [额外的 jar 路径...] [--config 自定义config.yml]
 *
 * 流程:JAR → ASM 静态分析(Inject + SecMan)→ AI 语义评价 → 报告输出。
 */
public class Main {

    public static void main(String[] args) throws Exception {
        // 无参数启动(如双击 jar)→ 打开图形界面;传参则走命令行。--nogui 可强制命令行。
        boolean noGui = false;
        for (String a : args) {
            if ("--nogui".equals(a)) {
                noGui = true;
            }
        }
        if (args.length == 0 && !noGui) {
            MainWindow.launch();
            return;
        }

        // 解析:--config 指定配置;--monitor 指定网络日志走监控模式;其余视为要扫描的 JAR 路径
        String configPath = AppConfig.resolveDefaultConfig();
        String monitorLogOverride = null;
        java.util.List<String> extraJars = new java.util.ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            if ("--config".equals(args[i]) && i + 1 < args.length) {
                configPath = args[++i];
            } else if ("--monitor".equals(args[i]) && i + 1 < args.length) {
                monitorLogOverride = args[++i];
            } else if ("--nogui".equals(args[i])) {
                // 已处理,跳过
            } else if ("--help".equals(args[i]) || "-h".equals(args[i])) {
                printUsage();
                return;
            } else {
                extraJars.add(args[i]);
            }
        }

        AppConfig cfg = AppConfig.load(Path.of(configPath));
        // 按配置设置控制台输出编码(UTF-8 / GBK)。
        setConsoleEncoding(cfg.consoleEncoding);

        // 监控模式:命令行 --monitor 或 config.monitor.enabled 触发
        if (monitorLogOverride != null || cfg.monitorEnabled) {
            String log = monitorLogOverride != null ? monitorLogOverride : cfg.monitorLogPath;
            runMonitorMode(log, cfg);
            return;
        }

        cfg.jars.addAll(extraJars);

        if (cfg.jars.isEmpty()) {
            System.err.println("错误: 未指定要扫描的 JAR。请在 " + configPath
                    + " 的 scan.jars 中配置(可填 JAR 或目录),或作为命令行参数传入。");
            printUsage();
            System.exit(2);
            return;
        }

        // 展开目录:scan.jars 中的目录项会被解析为其中所有 .jar
        List<String> targets = cfg.resolveJars();
        if (targets.isEmpty()) {
            System.err.println("错误: 未解析到任何可扫描的 .jar 文件。");
            System.exit(2);
            return;
        }
        if (targets.size() > 1) {
            System.out.println("共 " + targets.size() + " 个插件待扫描");
        }

        ScanService service = new ScanService(cfg);
        int worst = 0;
        for (String jar : targets) {
            try {
                ScanReport report = service.scanJar(jar);
                output(report, cfg);
                worst = Math.max(worst, report.highestRisk().weight());
            } catch (Exception e) {
                System.err.println("扫描失败: " + jar + " -> " + e.getMessage());
            }
        }
        // 以最高风险等级作为退出码(便于 CI 判定):HIGH/CRITICAL 视为失败
        System.exit(worst >= 3 ? 1 : 0);
    }

    private static void output(ScanReport report, AppConfig cfg) throws Exception {
        switch (cfg.format.toLowerCase()) {
            case "json" -> {
                JsonReporter jr = new JsonReporter();
                if (cfg.out != null && !cfg.out.isBlank()) {
                    jr.write(report, Path.of(cfg.out));
                    System.out.println("JSON 报告已写入: " + cfg.out);
                } else {
                    System.out.println(jr.toJson(report));
                }
            }
            case "html" -> {
                HtmlReporter hr = new HtmlReporter();
                String out = (cfg.out != null && !cfg.out.isBlank()) ? cfg.out : "report.html";
                hr.write(report, Path.of(out));
                System.out.println("HTML 报告已写入: " + out);
            }
            default -> new ConsoleReporter().print(report);
        }
    }

    /** 按指定字符集重新包装 System.out / System.err。无效字符集时回退 UTF-8。 */
    private static void setConsoleEncoding(String encoding) {
        java.nio.charset.Charset charset;
        try {
            charset = java.nio.charset.Charset.forName(
                    encoding == null || encoding.isBlank() ? "UTF-8" : encoding.trim());
        } catch (Exception e) {
            System.err.println("提示: 无法识别的控制台编码 '" + encoding + "',回退 UTF-8。");
            charset = java.nio.charset.StandardCharsets.UTF_8;
        }
        try {
            System.setOut(new java.io.PrintStream(
                    new java.io.FileOutputStream(java.io.FileDescriptor.out), true, charset));
            System.setErr(new java.io.PrintStream(
                    new java.io.FileOutputStream(java.io.FileDescriptor.err), true, charset));
        } catch (Exception e) {
            // 极端环境下失败则保持默认流,不影响功能
        }
    }

    /**
     * 运行时监控模式:读取 Agent 写出的网络事件日志,归因聚合,产出报告(可含 AI)。
     */
    private static void runMonitorMode(String logPath, AppConfig cfg) throws Exception {
        Path log = Path.of(logPath);
        if (!java.nio.file.Files.exists(log)) {
            System.err.println("错误: 网络事件日志不存在: " + logPath);
            System.err.println("请先用 -javaagent 挂载本工具到服务器采集网络事件。");
            System.exit(2);
            return;
        }
        System.out.println("正在归因分析网络事件...");
        ScanReport report = new ScanService(cfg).analyzeMonitorLog(log);
        output(report, cfg);
        System.exit(report.highestRisk().weight() >= 3 ? 1 : 0);
    }

    private static void printUsage() {
        System.out.println("""
                Mufu_ServerGuard —— Minecraft 插件后门检测工具
                用法: java -jar Mufu_ServerGuard.jar [额外的 jar 路径...] [选项]

                静态分析模式(默认):
                  扫描 JAR 插件的字节码,检测提权/命令执行/危险资源访问/native 加固等。
                  命令行传入的 jar 路径会追加到 config.yml 的 scan.jars 之后。

                运行时网络监控:
                  挂载采集(同一个 jar 作为 agent,需重启服务器一次):
                    java -javaagent:Mufu_ServerGuard.jar=out=net.jsonl -jar server.jar
                  --monitor <log>    分析 agent 采集的网络事件日志,归因到具体插件

                通用:
                  --config <path>   指定配置文件(默认同目录 config.yml)
                  -h, --help        显示帮助
                  报告格式、AI 后端、监控 allowlist 等均在 config.yml 配置。""");
    }
}
