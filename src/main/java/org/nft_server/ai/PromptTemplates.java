package org.nft_server.ai;

import org.nft_server.model.MethodFeature;
import org.nft_server.model.ScanReport;

import java.util.List;
import java.util.stream.Collectors;

/**
 * AI 提示词模板。集中管理便于迭代与本地化。
 *
 * 模板 A:事件处理逻辑分析 —— 输入方法伪代码,判断是否含未授权提权/命令执行等恶意行为。
 * 模板 B:API 调用上下文判断 —— 输入某方法的敏感调用序列,判断组合是否构成威胁。
 */
public final class PromptTemplates {

    private PromptTemplates() {
    }

    public static final String TEMPLATE_A = "A_EVENT_LOGIC";
    public static final String TEMPLATE_B = "B_API_SEQUENCE";
    public static final String TEMPLATE_C = "C_NETWORK_EGRESS";

    /** 统一的系统角色说明,要求模型以固定 JSON 结构回答,便于解析。 */
    public static final String SYSTEM_PROMPT = """
            你是一名 Minecraft 插件安全审计专家,擅长通过字节码行为特征识别后门。
            请基于给出的“行为特征摘要”判断是否存在恶意行为(如未授权提权、隐蔽命令执行、\
            数据外传、动态类加载规避等)。
            必须只输出一个 JSON 对象,字段如下:
            {"risk":"INFO|LOW|MEDIUM|HIGH|CRITICAL","verdict":"一句话结论","explanation":"简要理由"}
            不要输出 JSON 以外的任何内容。""";

    /**
     * 模板 A:针对单个(事件处理)方法的逻辑分析。
     */
    public static AiRequest buildEventLogicRequest(MethodFeature feature) {
        String target = feature.getClassName() + "#" + feature.getMethodName();
        String prompt = """
                【分析类型】事件处理逻辑分析
                【类名】%s
                【方法】%s%s
                【是否事件处理器】%s
                【监听事件】%s
                【方法行为摘要(伪代码)】
                %s
                请判断此方法是否包含恶意行为(尤其是未授权提权、隐蔽命令执行)。给出风险等级与解释。"""
                .formatted(
                        feature.getClassName(),
                        feature.getMethodName(), feature.getMethodDesc(),
                        feature.isEventHandler() ? "是" : "否",
                        feature.getEventType() == null ? "无" : feature.getEventType(),
                        feature.toPseudoCode());
        return new AiRequest(target, TEMPLATE_A, prompt);
    }

    /**
     * 模板 B:针对某方法内的敏感 API 调用序列分析。
     */
    public static AiRequest buildApiSequenceRequest(String target, List<String> calls) {
        String seq = calls.stream().map(s -> "  - " + s).collect(Collectors.joining("\n"));
        String prompt = """
                【分析类型】敏感 API 调用序列分析
                【目标】%s
                【调用序列】
                %s
                请判断这些调用的组合是否构成安全威胁(如下载并执行、反射规避、动态定义类隐藏来源等)。"""
                .formatted(target, seq);
        return new AiRequest(target, TEMPLATE_B, prompt);
    }

    /**
     * 模板 C:网络行为分析。输入某插件运行时观测到的外连目标列表,
     * 询问 AI 这些外连是否可疑(C2 回连 / 数据外传 / 正常的更新检查等)。
     */
    public static AiRequest buildNetworkRequest(String plugin, List<String> egress) {
        String list = egress.stream().map(s -> "  - " + s).collect(Collectors.joining("\n"));
        String prompt = """
                【分析类型】插件运行时网络外连分析
                【插件】%s
                【观测到的外连目标(运行时真实证据)】
                %s
                这些是插件实际发起的网络连接。请判断是否可疑:例如回连裸 IP / 动态域名(疑似 C2)、\
                向非官方地址上传数据(数据外传),还是正常行为(如向官方源检查更新)。\
                注意:运行时证据可信,但需结合目标信誉判断善恶。给出风险等级与解释。"""
                .formatted(plugin, list);
        return new AiRequest(plugin, TEMPLATE_C, prompt);
    }

    /**
     * 从报告中挑选值得送 AI 的目标,构建请求列表。
     *
     * 策略(确保“真正危险的方法”一定进 AI,而不是把预算浪费在无害方法上):
     *  1) 所有事件处理方法(模板 A,含过程间汇总的伪代码)
     *  2) 任何产生了静态发现(Inject 或 SecMan)的方法——优先用其 MethodFeature
     *     伪代码(信息更全,模板 A);无 feature 时回退为发现证据序列(模板 B)
     *
     * 同一 target 只送一次,避免重复计费。
     */
    public static List<AiRequest> buildRequests(ScanReport report) {
        List<AiRequest> requests = new java.util.ArrayList<>();
        java.util.Set<String> sent = new java.util.HashSet<>();

        // 方法特征索引:target -> MethodFeature,便于用伪代码构建模板 A
        java.util.Map<String, MethodFeature> featureByTarget = new java.util.HashMap<>();
        for (MethodFeature f : report.getFeatures()) {
            featureByTarget.put(f.getClassName() + "#" + f.getMethodName(), f);
        }

        // 1) 事件处理方法
        for (MethodFeature f : report.getFeatures()) {
            if (f.isEventHandler() && f.hasCalls()) {
                String target = f.getClassName() + "#" + f.getMethodName();
                if (sent.add(target)) {
                    requests.add(buildEventLogicRequest(f));
                }
            }
        }

        // 2) 运行时网络外连(MONITOR):按插件聚合走模板 C(网络行为分析)
        java.util.Map<String, List<String>> egressByPlugin = new java.util.LinkedHashMap<>();
        for (org.nft_server.model.Finding fd : report.getFindings()) {
            if (fd.getSource() == org.nft_server.model.Finding.Source.MONITOR) {
                egressByPlugin
                        .computeIfAbsent(fd.getClassName(), k -> new java.util.ArrayList<>())
                        .add("[" + fd.getRisk() + "] " + fd.getEvidence());
            }
        }
        egressByPlugin.forEach((plugin, egress) -> {
            String key = "NET::" + plugin;
            if (sent.add(key)) {
                requests.add(buildNetworkRequest(plugin, egress));
            }
        });

        // 3) 有静态发现的方法(Inject + SecMan),按方法聚合证据
        java.util.Map<String, List<String>> evidenceByMethod = new java.util.LinkedHashMap<>();
        for (org.nft_server.model.Finding fd : report.getFindings()) {
            if (fd.getSource() == org.nft_server.model.Finding.Source.MONITOR) {
                continue; // 已由模板 C 处理
            }
            evidenceByMethod
                    .computeIfAbsent(fd.getClassName() + "#" + fd.getMethodName(),
                            k -> new java.util.ArrayList<>())
                    .add("[" + fd.getRisk() + "/" + fd.getCategory() + "] " + fd.getEvidence());
        }
        evidenceByMethod.forEach((target, evidences) -> {
            if (!sent.add(target)) {
                return; // 已作为事件方法送过
            }
            MethodFeature f = featureByTarget.get(target);
            if (f != null && f.hasCalls()) {
                // 有方法特征:用伪代码(信息更完整)走模板 A
                requests.add(buildEventLogicRequest(f));
            } else {
                // 无特征(如 SecMan 命中但 Inject 未建 feature):走模板 B
                requests.add(buildApiSequenceRequest(target, evidences));
            }
        });

        return requests;
    }
}
