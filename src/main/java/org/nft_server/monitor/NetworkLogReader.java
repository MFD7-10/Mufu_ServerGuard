package org.nft_server.monitor;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 读取 Agent 写出的 JSONL 网络事件日志(每行一个 JSON 对象)。
 */
public class NetworkLogReader {

    private final Gson gson = new Gson();

    /**
     * 逐行解析,跳过空行与损坏行(不因个别坏行中断)。
     */
    public List<NetEvent> read(Path logPath) throws IOException {
        List<NetEvent> events = new ArrayList<>();
        List<String> lines = Files.readAllLines(logPath, StandardCharsets.UTF_8);
        for (String line : lines) {
            String s = line.trim();
            if (s.isEmpty()) {
                continue;
            }
            try {
                NetEvent e = gson.fromJson(s, NetEvent.class);
                if (e != null && e.host != null) {
                    events.add(e);
                }
            } catch (JsonSyntaxException ignored) {
                // 跳过损坏行
            }
        }
        return events;
    }
}
