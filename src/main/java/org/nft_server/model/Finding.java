package org.nft_server.model;

/**
 * 单条静态分析发现。定位到 类/方法/行号,并附带风险等级与证据说明。
 * 由 Inject / SecMan 等分析器产出,后续可再叠加 AI 评价。
 */
public class Finding {

    /** 发现的来源模块。 */
    public enum Source {
        INJECT,
        SECMAN,
        MONITOR
    }

    private final Source source;
    /** 细分类别,如 PRIVILEGE_ESCALATION、PROCESS、UNSAFE 等。 */
    private final String category;
    private final RiskLevel risk;

    private final String className;
    private final String methodName;
    private final String methodDesc;
    /** 源码行号,-1 表示无法映射(无调试信息)。 */
    private final int lineNumber;

    /** 人类可读的证据描述,例如具体命中的调用序列。 */
    private final String evidence;

    public Finding(Source source, String category, RiskLevel risk,
                   String className, String methodName, String methodDesc,
                   int lineNumber, String evidence) {
        this.source = source;
        this.category = category;
        this.risk = risk;
        this.className = className;
        this.methodName = methodName;
        this.methodDesc = methodDesc;
        this.lineNumber = lineNumber;
        this.evidence = evidence;
    }

    public Source getSource() {
        return source;
    }

    public String getCategory() {
        return category;
    }

    /** 类别的中文标签,用于报告展示;未知类别回退原始代码。 */
    public String categoryLabel() {
        return switch (category) {
            case "PRIVILEGE_ESCALATION" -> "提权";
            case "COMMAND_INJECTION" -> "命令注入";
            case "NETWORK_EGRESS" -> "网络外连";
            case "NATIVE_DROP_LOAD" -> "释放并加载本地库";
            case "PACKED_UNANALYZABLE" -> "已加固·不可分析";
            case "FILE" -> "文件操作";
            case "NETWORK" -> "网络访问";
            case "PROCESS" -> "进程创建";
            case "REFLECTION" -> "反射调用";
            case "UNSAFE" -> "底层/Unsafe";
            case "CLASSLOADING" -> "动态类加载";
            case "NATIVE_LOADING" -> "本地库加载";
            default -> category;
        };
    }

    public RiskLevel getRisk() {
        return risk;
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

    public int getLineNumber() {
        return lineNumber;
    }

    public String getEvidence() {
        return evidence;
    }

    public String location() {
        String line = lineNumber >= 0 ? ":" + lineNumber : "";
        return className + "#" + methodName + line;
    }
}
