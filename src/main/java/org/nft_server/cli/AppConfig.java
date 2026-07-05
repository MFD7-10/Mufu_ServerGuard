package org.nft_server.cli;

import org.nft_server.ai.AiConfig;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 应用配置。全部来自 config.yml,启动时无需命令行选项。
 * 唯一的命令行参数是要扫描的 JAR 路径(可选,会追加到 yml 中的 scan.jars)。
 */
public class AppConfig {

    /** 待扫描 JAR 列表。可包含目录,运行时由 {@link #resolveJars()} 展开。 */
    public final List<String> jars = new ArrayList<>();
    /** 报告格式:console | json | html。 */
    public String format = "console";
    /** 报告输出文件路径,可为空。 */
    public String out = "";
    /** 展开目录时是否递归子目录。 */
    public boolean recursive = true;
    /** 控制台输出编码:UTF-8 | GBK(Windows 传统 cmd 用 GBK)。 */
    public String consoleEncoding = "UTF-8";

    public final AiConfig ai = new AiConfig();

    // ---- 运行时网络监控(monitor 模式)----
    /** 是否启用 monitor 模式(读取 Agent 日志做归因分析)。 */
    public boolean monitorEnabled = false;
    /** Agent 写、主工具读的网络事件日志路径。 */
    public String monitorLogPath = "mufu-net-events.jsonl";
    /** 域名 allowlist(降噪:官方/CDN 视为 INFO)。 */
    public final List<String> monitorAllowlist = new ArrayList<>();

    /** 默认配置文件名。 */
    public static final String DEFAULT_CONFIG_NAME = "config.yml";

    /**
     * 解析默认配置文件路径,按优先级查找:
     *  1) jar 同目录的 config.yml(发布后的标准布局:jar 与 config.yml 并列)
     *  2) 当前工作目录的 config.yml
     *  3) 开发布局 src/config.yml(便于源码运行)
     * 都不存在时,从 jar 内置资源(classpath /config.yml)<b>自动释放</b>一份到 jar 同目录
     *(不可写则退到工作目录),返回释放后的路径。首次运行即得到一份可编辑的外部配置。
     */
    public static String resolveDefaultConfig() {
        Path jarDir = jarDir();

        // 1) jar 同目录
        if (jarDir != null) {
            Path adjacent = jarDir.resolve(DEFAULT_CONFIG_NAME);
            if (Files.exists(adjacent)) {
                return adjacent.toString();
            }
        }
        // 2) 当前工作目录
        Path cwd = Path.of(DEFAULT_CONFIG_NAME);
        if (Files.exists(cwd)) {
            return cwd.toString();
        }
        // 3) 开发布局
        Path dev = Path.of("src", DEFAULT_CONFIG_NAME);
        if (Files.exists(dev)) {
            return dev.toString();
        }
        // 4) 自动释放内置资源
        String extracted = extractBundledConfig(jarDir);
        if (extracted != null) {
            return extracted;
        }
        // 兜底
        return DEFAULT_CONFIG_NAME;
    }

    /** 定位 jar 所在目录;IDE 中运行等无法定位时返回 null。 */
    private static Path jarDir() {
        try {
            Path jar = Path.of(AppConfig.class.getProtectionDomain()
                    .getCodeSource().getLocation().toURI());
            // jar 运行时 getParent 是所在目录;类目录运行时(IDE)返回 target/classes
            return Files.isDirectory(jar) ? jar : jar.getParent();
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 从 classpath 释放内置 config.yml 到目标目录(优先 jar 同目录,不可写退到工作目录)。
     * @return 释放后的文件路径;资源缺失或释放失败返回 null
     */
    private static String extractBundledConfig(Path preferredDir) {
        try (InputStream in = AppConfig.class.getResourceAsStream("/" + DEFAULT_CONFIG_NAME)) {
            if (in == null) {
                return null; // jar 内无内置资源
            }
            byte[] bytes = in.readAllBytes();
            // 依次尝试:jar 同目录 → 工作目录
            for (Path dir : new Path[]{preferredDir, Path.of(".")}) {
                if (dir == null) {
                    continue;
                }
                Path target = dir.resolve(DEFAULT_CONFIG_NAME);
                try {
                    Files.write(target, bytes);
                    System.err.println("提示: 已释放内置配置到 " + target + ",可编辑后重新运行。");
                    return target.toString();
                } catch (IOException writeFail) {
                    // 该目录不可写,尝试下一个
                }
            }
        } catch (Exception ignored) {
            // 释放失败,交由上层兜底
        }
        return null;
    }

    /**
     * 从 config.yml 加载配置。文件不存在时返回一份默认配置(mock 模式),不报错。
     */
    @SuppressWarnings("unchecked")
    public static AppConfig load(Path configPath) throws IOException {
        AppConfig cfg = new AppConfig();
        if (!Files.exists(configPath)) {
            System.err.println("提示: 未找到 " + configPath + ",使用内置默认配置(AI=mock)。");
            return cfg;
        }
        Map<String, Object> root;
        try (InputStream in = Files.newInputStream(configPath)) {
            Object loaded = new Yaml().load(in);
            root = loaded instanceof Map ? (Map<String, Object>) loaded : Map.of();
        }

        Map<String, Object> scan = asMap(root.get("scan"));
        if (scan != null) {
            Object jarsObj = scan.get("jars");
            if (jarsObj instanceof List<?> list) {
                // 列表写法: jars: [a.jar, dir/]
                for (Object o : list) {
                    if (o != null) cfg.jars.add(String.valueOf(o));
                }
            } else if (jarsObj instanceof String s) {
                // 单值写法: jars: dir/  —— 兼容,避免误写为字符串时被忽略
                if (!s.isBlank()) cfg.jars.add(s);
            }
            cfg.format = str(scan, "format", cfg.format);
            cfg.out = str(scan, "out", cfg.out);
            cfg.recursive = bool(scan, "recursive", cfg.recursive);
            cfg.consoleEncoding = str(scan, "console_encoding", cfg.consoleEncoding);
        }

        Map<String, Object> ai = asMap(root.get("ai"));
        if (ai != null) {
            cfg.ai.enabled = bool(ai, "enabled", cfg.ai.enabled);
            cfg.ai.mode = str(ai, "mode", cfg.ai.mode);
            cfg.ai.apiBase = str(ai, "base_url", cfg.ai.apiBase);
            cfg.ai.model = str(ai, "model", cfg.ai.model);
            cfg.ai.apiKey = str(ai, "api_key", cfg.ai.apiKey);
            cfg.ai.batchSize = intVal(ai, "batch_size", cfg.ai.batchSize);
            cfg.ai.timeoutSeconds = intVal(ai, "timeout_seconds", cfg.ai.timeoutSeconds);
            Map<String, Object> extra = asMap(ai.get("extra_params"));
            if (extra != null) {
                cfg.ai.extraParams.putAll(extra);
            }
        }

        // API Key 回退:config 留空时读环境变量,避免把密钥写进配置文件入库
        if (cfg.ai.apiKey == null || cfg.ai.apiKey.isBlank()) {
            cfg.ai.apiKey = System.getenv().getOrDefault("OPENAI_API_KEY", "");
        }

        Map<String, Object> monitor = asMap(root.get("monitor"));
        if (monitor != null) {
            cfg.monitorEnabled = bool(monitor, "enabled", cfg.monitorEnabled);
            cfg.monitorLogPath = str(monitor, "log_path", cfg.monitorLogPath);
            Object al = monitor.get("allowlist");
            if (al instanceof List<?> list) {
                for (Object o : list) {
                    if (o != null) cfg.monitorAllowlist.add(String.valueOf(o));
                }
            }
        }
        return cfg;
    }

    /**
     * 把 {@link #jars} 中的每一项解析为实际的 JAR 文件路径:
     *  - 指向 .jar 文件:原样保留
     *  - 指向目录:展开其中所有 .jar(recursive=true 时含子目录)
     *  - 不存在的路径:跳过并告警
     *
     * 结果去重并保持稳定顺序(按路径字典序),便于确定性输出。
     *
     * @return 去重后的 JAR 文件路径列表
     */
    public List<String> resolveJars() throws IOException {
        java.util.LinkedHashSet<String> resolved = new java.util.LinkedHashSet<>();
        // 先排序输入项,保证跨平台输出一致
        List<String> sortedInputs = new ArrayList<>(jars);
        sortedInputs.sort(String::compareTo);

        for (String raw : sortedInputs) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            Path p = Path.of(raw.trim());
            if (!Files.exists(p)) {
                System.err.println("提示: 路径不存在,跳过 -> " + raw);
                continue;
            }
            if (Files.isDirectory(p)) {
                List<String> found = expandDir(p);
                if (found.isEmpty()) {
                    System.err.println("提示: 目录内未找到 .jar -> " + raw);
                }
                resolved.addAll(found);
            } else if (isJar(p)) {
                resolved.add(p.toString());
            } else {
                System.err.println("提示: 非 .jar 文件,跳过 -> " + raw);
            }
        }
        return new ArrayList<>(resolved);
    }

    /** 展开目录下的所有 .jar,按路径排序。recursive 决定是否深入子目录。 */
    private List<String> expandDir(Path dir) throws IOException {
        int depth = recursive ? Integer.MAX_VALUE : 1;
        try (java.util.stream.Stream<Path> stream = Files.walk(dir, depth)) {
            return stream
                    .filter(Files::isRegularFile)
                    .filter(AppConfig::isJar)
                    .map(Path::toString)
                    .sorted()
                    .collect(java.util.stream.Collectors.toList());
        }
    }

    private static boolean isJar(Path p) {
        return p.getFileName().toString().toLowerCase().endsWith(".jar");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : null;
    }

    private static String str(Map<String, Object> m, String k, String def) {
        Object v = m.get(k);
        return v == null ? def : String.valueOf(v);
    }

    private static boolean bool(Map<String, Object> m, String k, boolean def) {
        Object v = m.get(k);
        if (v instanceof Boolean b) return b;
        return v == null ? def : Boolean.parseBoolean(String.valueOf(v));
    }

    private static int intVal(Map<String, Object> m, String k, int def) {
        Object v = m.get(k);
        if (v instanceof Number n) return n.intValue();
        try {
            return v == null ? def : Integer.parseInt(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
