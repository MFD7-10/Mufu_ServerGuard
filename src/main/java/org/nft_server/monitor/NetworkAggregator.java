package org.nft_server.monitor;

import org.nft_server.model.Finding;
import org.nft_server.model.RiskLevel;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 网络事件聚合与风险裁定。
 *
 * 按 (plugin, host, port) 聚合去重,统计频次与时间跨度,再结合 allowlist 与
 * 目标特征(私有 IP / 裸公网 IP / 可疑 TLD)给出风险等级,产出 MONITOR 类 Finding。
 *
 * 原则:运行时"连了哪里"是<b>事实证据</b>,但善恶仍需结合目标信誉判断;
 * allowlist(官方/常见 CDN)用于降噪,不代表其它目标一定是恶意。
 */
public class NetworkAggregator {

    private final List<String> allowlist;

    public NetworkAggregator(List<String> allowlist) {
        this.allowlist = allowlist == null ? List.of() : allowlist;
    }

    /** 聚合键。 */
    private static final class Key {
        final String plugin, host;
        final int port;
        Key(String plugin, String host, int port) {
            this.plugin = plugin; this.host = host; this.port = port;
        }
        @Override public boolean equals(Object o) {
            if (!(o instanceof Key k)) return false;
            return port == k.port && plugin.equals(k.plugin) && host.equals(k.host);
        }
        @Override public int hashCode() {
            return (plugin + "|" + host + "|" + port).hashCode();
        }
    }

    private static final class Agg {
        long count;
        long firstTs = Long.MAX_VALUE, lastTs;
        String topClass;
        boolean hasConnect;
    }

    /**
     * 把事件聚合成 Finding 列表(按风险从高到低)。
     */
    public List<Finding> aggregate(List<NetEvent> events) {
        Map<Key, Agg> map = new LinkedHashMap<>();
        for (NetEvent e : events) {
            String plugin = e.plugin == null || e.plugin.isBlank() ? "?" : e.plugin;
            Key key = new Key(plugin, e.host, e.port);
            Agg a = map.computeIfAbsent(key, k -> new Agg());
            a.count++;
            a.firstTs = Math.min(a.firstTs, e.ts);
            a.lastTs = Math.max(a.lastTs, e.ts);
            if (a.topClass == null) a.topClass = e.topClass;
            if ("connect".equals(e.type)) a.hasConnect = true;
        }

        List<Finding> findings = new ArrayList<>();
        for (Map.Entry<Key, Agg> en : map.entrySet()) {
            Key k = en.getKey();
            Agg a = en.getValue();
            RiskLevel risk = classify(k.host, a);
            String portStr = k.port >= 0 ? ":" + k.port : "";
            String evidence = String.format(
                    "插件 [%s] 外连 %s%s (%s, 命中%d次)。发起类: %s",
                    k.plugin, k.host, portStr,
                    a.hasConnect ? "已建立连接" : "仅DNS解析",
                    a.count, a.topClass);
            findings.add(new Finding(
                    Finding.Source.MONITOR,
                    "NETWORK_EGRESS",
                    risk,
                    k.plugin, a.topClass == null ? "?" : a.topClass, "",
                    -1,
                    evidence));
        }
        findings.sort((x, y) -> y.getRisk().weight() - x.getRisk().weight());
        return findings;
    }

    /**
     * 目标风险启发式:
     *  - allowlist 命中(官方/CDN)→ INFO
     *  - 本地/私有网段 → LOW
     *  - 裸公网 IP(无域名,常见于 C2)→ HIGH
     *  - 可疑 TLD → HIGH
     *  - 其它公网域名 → MEDIUM
     */
    private RiskLevel classify(String host, Agg a) {
        if (isAllowlisted(host)) {
            return RiskLevel.INFO;
        }
        if (isPrivateOrLocal(host)) {
            return RiskLevel.LOW;
        }
        boolean isIp = looksLikeIpv4(host);
        if (isIp) {
            // 裸公网 IP 且已建立连接:C2 常见特征
            return a.hasConnect ? RiskLevel.HIGH : RiskLevel.MEDIUM;
        }
        if (hasSuspiciousTld(host)) {
            return RiskLevel.HIGH;
        }
        return RiskLevel.MEDIUM;
    }

    private boolean isAllowlisted(String host) {
        for (String pat : allowlist) {
            if (matchGlob(pat.trim(), host)) {
                return true;
            }
        }
        return false;
    }

    /** 简单通配匹配:支持前导 *. 通配子域。 */
    private boolean matchGlob(String pattern, String host) {
        if (pattern.isEmpty()) return false;
        if (pattern.startsWith("*.")) {
            String suffix = pattern.substring(1); // ".example.com"
            return host.endsWith(suffix) || host.equals(pattern.substring(2));
        }
        return host.equalsIgnoreCase(pattern);
    }

    private boolean isPrivateOrLocal(String host) {
        if (host.equals("localhost") || host.equals("127.0.0.1") || host.equals("::1")) {
            return true;
        }
        return host.startsWith("10.") || host.startsWith("192.168.")
                || host.startsWith("169.254.")
                || host.matches("^172\\.(1[6-9]|2\\d|3[01])\\..*");
    }

    private boolean looksLikeIpv4(String host) {
        return host.matches("^\\d{1,3}(\\.\\d{1,3}){3}$");
    }

    private boolean hasSuspiciousTld(String host) {
        String h = host.toLowerCase();
        String[] sus = {".tk", ".top", ".xyz", ".gq", ".ml", ".cf", ".ga",
                ".ddns.net", ".no-ip.", ".duckdns.org"};
        for (String t : sus) {
            if (h.endsWith(t) || h.contains(t)) {
                return true;
            }
        }
        return false;
    }
}
