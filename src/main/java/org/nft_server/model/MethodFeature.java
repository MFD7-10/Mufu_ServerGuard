package org.nft_server.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 方法的简化行为特征。捕获方法签名、是否事件处理器、以及方法体内
 * 按顺序出现的“关注调用”序列。这是提交给 AI 做语义判断的核心载体
 * ——只传抽象后的调用摘要,而非原始字节码。
 */
public class MethodFeature {

    private final String className;
    private final String methodName;
    private final String methodDesc;

    /** 是否带有 @EventHandler(或等价的事件监听)注解。 */
    private boolean eventHandler;
    /** 事件处理方法的第一个参数类型(即所监听的事件),可为 null。 */
    private String eventType;

    /** 按字节码顺序记录的关注调用摘要,用于生成伪代码/控制流描述。 */
    private final List<CallSite> calls = new ArrayList<>();

    public MethodFeature(String className, String methodName, String methodDesc) {
        this.className = className;
        this.methodName = methodName;
        this.methodDesc = methodDesc;
    }

    /**
     * 一次方法调用点的简化记录。
     */
    public static class CallSite {
        /** 被调方法的 owner,内部形式(如 org/bukkit/entity/Player)。 */
        public final String owner;
        public final String name;
        public final String desc;
        public final int lineNumber;
        /**
         * 参数来源的启发式判定:CONSTANT(常量)、DYNAMIC(方法参数/字段/其他返回值)、
         * UNKNOWN。用于粗略数据流,细判交给 AI。
         */
        public final String argSource;
        /** 到达该调用的本类方法路径,如 "cleanUp"。直接调用则为 null。 */
        public final String via;
        /**
         * 命令执行者身份(仅对命令执行类调用有意义):
         * CONSOLE(控制台,最高权限)、OP、PLAYER、UNKNOWN。其他调用为 null。
         */
        public final String executor;

        public CallSite(String owner, String name, String desc, int lineNumber,
                        String argSource, String via, String executor) {
            this.owner = owner;
            this.name = name;
            this.desc = desc;
            this.lineNumber = lineNumber;
            this.argSource = argSource;
            this.via = via;
            this.executor = executor;
        }

        /** 生成一行可读伪代码,如 Player.setOp(...) @L42 [CONSTANT]。 */
        public String toPseudo() {
            String simpleOwner = owner.substring(owner.lastIndexOf('/') + 1);
            String line = lineNumber >= 0 ? " @L" + lineNumber : "";
            String path = via != null ? " (经 " + via + ")" : "";
            String exec = executor != null ? " {执行身份=" + executor + "}" : "";
            return simpleOwner + "." + name + "(...)" + line + " [" + argSource + "]" + exec + path;
        }
    }

    public void addCall(CallSite call) {
        calls.add(call);
    }

    public boolean hasCalls() {
        return !calls.isEmpty();
    }

    /** 生成整个方法的简化控制流/调用序列描述,供 AI 模板使用。 */
    public String toPseudoCode() {
        StringBuilder sb = new StringBuilder();
        sb.append(eventHandler ? "@EventHandler " : "");
        sb.append(methodName).append(methodDesc);
        if (eventType != null) {
            sb.append("  // event: ").append(eventType);
        }
        sb.append("\n");
        for (CallSite c : calls) {
            sb.append("    ").append(c.toPseudo()).append("\n");
        }
        return sb.toString();
    }

    public String getClassName() {
        return className;
    }

    public String getMethodName() {
        return methodName;
    }

    public String getMethodDesc() {
        return methodDesc;
    }

    public boolean isEventHandler() {
        return eventHandler;
    }

    public void setEventHandler(boolean eventHandler) {
        this.eventHandler = eventHandler;
    }

    public String getEventType() {
        return eventType;
    }

    public void setEventType(String eventType) {
        this.eventType = eventType;
    }

    public List<CallSite> getCalls() {
        return calls;
    }
}
