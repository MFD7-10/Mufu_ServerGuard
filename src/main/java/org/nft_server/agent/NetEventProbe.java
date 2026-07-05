package org.nft_server.agent;

/**
 * 网络事件探针。被插桩后的 JDK 类(InetAddress/Socket/...)在方法入口回调本类的
 * 静态方法。因随 Agent jar 追加进 bootstrap classpath,对被插桩的 JDK 类可见。
 *
 * 设计要求:
 *  - 全静态、零第三方依赖,尽量少的逻辑(运行在生产服热路径上)
 *  - {@link ThreadLocal} 防重入:归因/写日志内部可能又触发网络调用(如 DNS),
 *    若不防护会无限递归
 *  - 任何异常都吞掉,绝不影响被监控程序
 */
public final class NetEventProbe {

    public static final String TYPE_RESOLVE = "resolve";
    public static final String TYPE_CONNECT = "connect";

    /** 防重入:探针内部触发的网络调用不再记录。 */
    private static final ThreadLocal<Boolean> IN_PROBE = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private NetEventProbe() {
    }

    /** DNS 解析出口:InetAddress.getAllByName / getByName。 */
    public static void onResolve(String host) {
        emit(TYPE_RESOLVE, host, -1);
    }

    /**
     * 连接出口(SocketAddress 形式)。被插桩的 Socket.connect / SocketChannelImpl.connect
     * 直接把 SocketAddress 传进来,这里解析出 host:port。
     * 参数类型必须与插桩处 INVOKESTATIC 的描述符一致:(Ljava/net/SocketAddress;)V。
     */
    public static void onConnectAddr(java.net.SocketAddress socketAddress) {
        try {
            if (socketAddress instanceof java.net.InetSocketAddress isa) {
                // 优先用主机名(未解析时是域名),否则用 IP
                String host = isa.isUnresolved()
                        ? isa.getHostString()
                        : (isa.getAddress() != null ? isa.getAddress().getHostAddress() : isa.getHostString());
                emit(TYPE_CONNECT, host, isa.getPort());
            }
        } catch (Throwable ignored) {
        }
    }

    private static void emit(String type, String host, int port) {
        if (Boolean.TRUE.equals(IN_PROBE.get())) {
            return; // 防重入
        }
        IN_PROBE.set(Boolean.TRUE);
        try {
            EventWriter w = EventWriter.get();
            if (w == null || host == null || host.isEmpty()) {
                return;
            }
            StackAttributor.Attribution attr = StackAttributor.attribute();
            w.record(type, host, port, attr.plugin, attr.topClass,
                    Thread.currentThread().getName());
        } catch (Throwable ignored) {
            // 监控绝不影响业务
        } finally {
            IN_PROBE.set(Boolean.FALSE);
        }
    }
}
