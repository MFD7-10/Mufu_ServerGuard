package org.nft_server.agent;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 运行时网络事件写入器。线程安全,追加写 JSONL(每行一个 JSON 事件)。
 *
 * 刻意<b>零第三方依赖</b>(手写 JSON、不引 Gson),因为本类会随 Agent 运行在
 * 被监控的生产服 JVM 内,依赖越少对目标环境的污染与冲突风险越低。
 *
 * 去重限流:相同 (plugin, host, port, type) 在进程生命周期内只写一次首现事件,
 * 后续仅累加计数,进程退出时可由调用方决定是否落盘汇总,避免高频外连把日志写爆。
 */
public final class EventWriter {

    private static volatile EventWriter INSTANCE;

    private final BufferedWriter writer;
    /** 已写过的事件键 -> 命中计数,用于去重与限流。 */
    private final ConcurrentHashMap<String, AtomicLong> seen = new ConcurrentHashMap<>();
    private final Object writeLock = new Object();

    private EventWriter(Path out) throws IOException {
        if (out.getParent() != null) {
            Files.createDirectories(out.getParent());
        }
        this.writer = new BufferedWriter(new OutputStreamWriter(
                Files.newOutputStream(out, StandardOpenOption.CREATE, StandardOpenOption.APPEND),
                StandardCharsets.UTF_8));
    }

    /** 初始化单例。premain 阶段调用一次。 */
    public static synchronized void init(Path out) throws IOException {
        if (INSTANCE == null) {
            INSTANCE = new EventWriter(out);
            Runtime.getRuntime().addShutdownHook(new Thread(EventWriter::closeQuietly));
        }
    }

    public static EventWriter get() {
        return INSTANCE;
    }

    /**
     * 记录一个网络事件。首次出现的 (type,host,port,plugin) 组合写入一行;
     * 重复出现仅累加计数,不再写行。
     */
    public void record(String type, String host, int port, String plugin, String topClass, String thread) {
        String key = type + "|" + host + "|" + port + "|" + plugin;
        AtomicLong counter = seen.computeIfAbsent(key, k -> new AtomicLong());
        long n = counter.incrementAndGet();
        if (n > 1) {
            return; // 已写过首现事件,后续只累加不写盘
        }
        String line = toJson(System.currentTimeMillis(), type, host, port, plugin, topClass, thread);
        synchronized (writeLock) {
            try {
                writer.write(line);
                writer.write('\n');
                writer.flush();
            } catch (IOException ignored) {
                // 监控失败不应影响被监控的生产服,静默吞掉
            }
        }
    }

    /** 手写 JSON,转义必要字符。 */
    private String toJson(long ts, String type, String host, int port,
                          String plugin, String topClass, String thread) {
        StringBuilder sb = new StringBuilder(160);
        sb.append('{');
        sb.append("\"ts\":").append(ts).append(',');
        sb.append("\"type\":\"").append(esc(type)).append("\",");
        sb.append("\"host\":\"").append(esc(host)).append("\",");
        sb.append("\"port\":").append(port).append(',');
        sb.append("\"plugin\":\"").append(esc(plugin)).append("\",");
        sb.append("\"topClass\":\"").append(esc(topClass)).append("\",");
        sb.append("\"thread\":\"").append(esc(thread)).append('"');
        sb.append('}');
        return sb.toString();
    }

    private static String esc(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    private static void closeQuietly() {
        EventWriter i = INSTANCE;
        if (i != null) {
            synchronized (i.writeLock) {
                try {
                    i.writer.flush();
                    i.writer.close();
                } catch (IOException ignored) {
                }
            }
        }
    }
}
