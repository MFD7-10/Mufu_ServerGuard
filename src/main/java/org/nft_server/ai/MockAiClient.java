package org.nft_server.ai;

import org.nft_server.model.RiskLevel;

import java.util.ArrayList;
import java.util.List;

/**
 * 本地模拟 AI 后端。不调用任何外部服务,基于提示词文本中的关键词做
 * 启发式裁决。用途:
 *  - 默认后端,保证整条分析→报告流程在无网络/无 API key 时也能跑通
 *  - 作为 {@link AiClient} 契约的参考实现与回归基线
 */
public class MockAiClient implements AiClient {

    @Override
    public String backendName() {
        return "MockAI(本地模拟)";
    }

    @Override
    public List<AiResult> analyze(List<AiRequest> requests) {
        List<AiResult> results = new ArrayList<>(requests.size());
        for (AiRequest req : requests) {
            results.add(evaluate(req));
        }
        return results;
    }

    private AiResult evaluate(AiRequest req) {
        String p = req.prompt;
        RiskLevel risk = RiskLevel.INFO;
        String verdict = "未见明显恶意行为";
        StringBuilder reason = new StringBuilder("模拟判定: ");

        // 关键词启发式(仅用于打通流程,真实判断请切换到 python 后端)
        boolean hasSetOp = p.contains("setOp");
        boolean hasCommand = p.contains("dispatchCommand") || p.contains("performCommand");
        boolean hasClassLoading = p.contains("动态定义类") || p.contains("defineClass")
                || p.contains("动态类加载");
        boolean hasProcess = p.contains("执行外部命令") || p.contains("启动外部进程");
        boolean hasNetwork = p.contains("网络访问") || p.contains("URL 连接")
                || p.contains("HTTP 请求");
        boolean dynamicArg = p.contains("DYNAMIC");
        boolean consoleExec = p.contains("执行身份=CONSOLE") || p.contains("控制台身份");
        boolean nativeLoad = p.contains("本地库") || p.contains("System.load")
                || p.contains("loadLibrary") || p.contains("NATIVE");
        boolean nativeDropLoad = p.contains("释放文件再") || p.contains("NATIVE_DROP_LOAD");
        // 已识别为已知加固器,或类名形似 native 加载器 → 视为“不可分析”,保持中立
        boolean packed = p.contains("PACKED_UNANALYZABLE") || p.contains("加固器指纹")
                || p.contains("加固产物");

        // 加固产物优先且主导裁决:核心逻辑在 native 层,字节码里的 defineClass 等
        // 特征是加固器脚手架而非恶意证据,不应据此判后门。直接给出中立结论。
        if (packed) {
            return new AiResult(req.target, RiskLevel.MEDIUM,
                    "已加固(native),字节码不可分析;加固合法插件与后门均用此手法,需沙箱/逆向确认",
                    "模拟判定: 命中加固器指纹或形似 native 加载器,核心逻辑位于 native 层,"
                            + "字节码扫描无法判定善恶。");
        }

        if (hasClassLoading) {
            risk = RiskLevel.CRITICAL;
            verdict = "疑似动态类加载规避,隐藏后门来源";
            reason.append("命中动态类定义特征; ");
        }
        // native 相关判定:加固与后门共用此手法,字节码无法判善恶 → 中立,不武断判后门
        if (nativeDropLoad) {
            risk = risk.max(RiskLevel.HIGH);
            verdict = "释放并加载 native 库,核心逻辑在 native 层无法静态审计,需沙箱/逆向确认";
            reason.append("释放文件 + native 库加载组合; ");
        } else if (nativeLoad && !hasClassLoading) {
            risk = risk.max(RiskLevel.MEDIUM);
            verdict = "存在本地库(JNI)加载,核心逻辑可能在 native 层,需人工/沙箱确认";
            reason.append("检测到 native 库加载; ");
        }
        // 命令执行后门:控制台身份 + 动态命令参数(不可信输入→最高权限执行)
        if (hasCommand && consoleExec && dynamicArg) {
            risk = risk.max(RiskLevel.CRITICAL);
            verdict = "疑似命令执行后门:控制台身份执行内容可控的命令";
            reason.append("控制台身份 + 动态命令参数; ");
        }
        if (hasSetOp && hasCommand) {
            risk = risk.max(RiskLevel.CRITICAL);
            verdict = "疑似临时提权 + 隐蔽命令执行后门";
            reason.append("提权与命令执行同现; ");
        } else if (hasSetOp) {
            risk = risk.max(RiskLevel.HIGH);
            verdict = "存在 OP 权限改动,需人工确认是否授权";
            reason.append("检测到 OP 权限改动; ");
        }
        if (hasProcess) {
            risk = risk.max(RiskLevel.HIGH);
            reason.append("存在外部进程执行; ");
        }
        if (hasNetwork && dynamicArg) {
            risk = risk.max(RiskLevel.HIGH);
            reason.append("存在指向动态目标的网络访问(疑似数据外传/下载); ");
        } else if (hasNetwork) {
            risk = risk.max(RiskLevel.MEDIUM);
            reason.append("存在网络访问; ");
        }

        // 运行时网络外连分析(模板 C):基于观测到的目标做信誉启发式
        if (p.contains("网络外连分析") || p.contains("外连目标")) {
            boolean bareIp = p.matches("(?s).*\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}.*");
            boolean connected = p.contains("已建立连接");
            boolean susTld = p.contains(".tk") || p.contains(".top") || p.contains(".xyz")
                    || p.contains("ddns") || p.contains("no-ip") || p.contains("duckdns");
            if (bareIp && connected) {
                risk = risk.max(RiskLevel.HIGH);
                verdict = "疑似回连裸公网 IP(需确认是否 C2)";
                reason.append("外连裸公网 IP 且已建立连接; ");
            } else if (susTld) {
                risk = risk.max(RiskLevel.HIGH);
                verdict = "外连可疑动态域名(DDNS/免费 TLD),需确认";
                reason.append("命中可疑 TLD/动态域名; ");
            } else {
                risk = risk.max(RiskLevel.MEDIUM);
                verdict = "存在外连,需结合目标信誉人工确认";
                reason.append("观测到网络外连; ");
            }
        }

        if (risk == RiskLevel.INFO) {
            reason.append("无高危特征组合");
        }
        return new AiResult(req.target, risk, verdict, reason.toString());
    }
}
