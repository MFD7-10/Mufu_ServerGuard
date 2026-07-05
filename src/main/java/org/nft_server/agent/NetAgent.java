package org.nft_server.agent;

import java.io.InputStream;
import java.io.File;
import java.io.OutputStream;
import java.lang.instrument.Instrumentation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

/**
 * 运行时网络监控 Agent 入口(premain)。
 *
 * 挂载方式:
 *   java -javaagent:Mufu_ServerGuard.jar=out=net-events.jsonl -jar server.jar
 *
 * 与静态分析共用同一个 JAR:普通 {@code java -jar} 走 Main(静态分析),
 * 作为 {@code -javaagent} 挂载则走本 premain(运行时监控)。
 *
 * 只观测不拦截:hook 网络出口 → 归因到插件 → 写 JSONL,由主工具离线聚合分析。
 * 抓不到 native 层绕过 JVM 的原生 socket(原理限制,README 已说明)。
 */
public final class NetAgent {

    private NetAgent() {
    }

    public static void premain(String agentArgs, Instrumentation inst) {
        try {
            String out = parseArg(agentArgs, "out", "mufu-net-events.jsonl");

            // 关键:只把"零依赖的探针类"放进 bootstrap classpath,再经 bootstrap loader
            // 初始化 EventWriter。绝不能 append 整个 fat jar——那会把 SnakeYAML/Gson/ASM
            // 塞进 bootstrap(优先级最高),覆盖并污染被监控服务器自身的同名依赖,导致其崩溃。
            appendProbeClassesToBootstrap(inst);

            // 经 bootstrap loader 反射初始化 EventWriter,保证与探针同一份
            Class<?> ew = Class.forName("org.nft_server.agent.EventWriter", true, null);
            ew.getMethod("init", Path.class).invoke(null, Path.of(out));

            NetHookTransformer transformer = new NetHookTransformer();
            inst.addTransformer(transformer, true);

            // 目标 JDK 类通常已被加载 → 触发 retransform 使插桩生效
            transformer.retransformTargets(inst);

            log("已挂载,网络事件输出: " + out);
        } catch (Throwable t) {
            // Agent 初始化失败绝不能拖垮被监控的服务器
            log("初始化失败(已忽略,不影响服务器运行): " + t);
        }
    }

    /**
     * 只提取"零第三方依赖的探针类"到一个最小临时 jar,append 到 bootstrap classpath。
     *
     * 这些类(EventWriter / NetEventProbe / StackAttributor 及其内部类)只依赖 JDK,
     * 会被插桩后的 JDK 核心类回调,必须对 bootstrap loader 可见且与 premain 同一份。
     *
     * 依赖 ASM 的类(NetAgent / NetHookTransformer)<b>不</b>进 bootstrap——它们留在
     * app classloader 正常工作。绝不 append 整个 fat jar,以免污染服务器的 SnakeYAML 等依赖。
     */
    private static void appendProbeClassesToBootstrap(Instrumentation inst) throws Exception {
        // 需要放进 bootstrap 的探针类前缀(含内部类,如 EventWriter$Lambda)
        String[] probePrefixes = {
                "org/nft_server/agent/EventWriter",
                "org/nft_server/agent/NetEventProbe",
                "org/nft_server/agent/StackAttributor",
        };

        File self = new File(NetAgent.class.getProtectionDomain()
                .getCodeSource().getLocation().toURI());
        if (!self.isFile()) {
            log("警告: 无法定位自身 jar(可能在 IDE 中运行),探针可能对 JDK 类不可见");
            return;
        }

        Path probeJar = Files.createTempFile("mufu-probe-", ".jar");
        probeJar.toFile().deleteOnExit();

        try (JarFile src = new JarFile(self);
             JarOutputStream out = new JarOutputStream(Files.newOutputStream(probeJar))) {
            Enumeration<JarEntry> entries = src.entries();
            while (entries.hasMoreElements()) {
                JarEntry e = entries.nextElement();
                String name = e.getName();
                if (!isProbeClass(name, probePrefixes)) {
                    continue;
                }
                out.putNextEntry(new JarEntry(name));
                try (InputStream in = src.getInputStream(e)) {
                    copy(in, out);
                }
                out.closeEntry();
            }
        }
        inst.appendToBootstrapClassLoaderSearch(new JarFile(probeJar.toFile()));
        log("探针类已隔离加载(不污染服务器依赖): " + probeJar);
    }

    private static boolean isProbeClass(String entryName, String[] prefixes) {
        if (!entryName.endsWith(".class")) {
            return false;
        }
        String base = entryName.substring(0, entryName.length() - ".class".length());
        for (String p : prefixes) {
            // 精确类或其内部类(EventWriter$1 / EventWriter$Lambda 等)
            if (base.equals(p) || base.startsWith(p + "$")) {
                return true;
            }
        }
        return false;
    }

    private static void copy(InputStream in, OutputStream out) throws java.io.IOException {
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
    }

    /** 解析 agent 参数 key=value,以逗号分隔。 */
    private static String parseArg(String args, String key, String def) {
        if (args == null || args.isBlank()) {
            return def;
        }
        for (String part : args.split(",")) {
            int eq = part.indexOf('=');
            if (eq > 0 && part.substring(0, eq).trim().equals(key)) {
                return part.substring(eq + 1).trim();
            }
        }
        return def;
    }

    static void log(String msg) {
        System.err.println("[Mufu-Agent] " + msg);
    }
}
