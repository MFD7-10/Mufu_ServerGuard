package org.nft_server.monitor;

/**
 * 运行时网络事件(与 Agent 写出的 JSONL 每行结构对应)。
 */
public class NetEvent {
    public long ts;
    public String type;      // resolve | connect
    public String host;      // 域名或 IP
    public int port;         // -1 表示无(resolve 事件)
    public String plugin;    // 归因到的插件名
    public String topClass;  // 发起调用的业务类
    public String thread;
}
