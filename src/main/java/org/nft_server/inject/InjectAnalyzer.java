package org.nft_server.inject;

import org.nft_server.core.Analyzer;
import org.nft_server.core.AsmUtil;
import org.nft_server.dataflow.ArgSourceHeuristic;
import org.nft_server.model.Finding;
import org.nft_server.model.MethodFeature;
import org.nft_server.model.RiskLevel;
import org.nft_server.model.ScanReport;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Inject 模块分析器。
 *
 * 目标:从所有事件处理方法(@EventHandler)出发,追踪其对玩家/服务器状态的
 * 实际改动与命令执行。关键点在于<b>过程间(类内)追踪</b>:后门常把恶意调用
 * 拆进插件自己的私有方法(如 onChat → setPermissions → dispatchCommand),
 * 若只孤立看事件方法本身就会漏报。因此从事件方法沿本类方法调用链 DFS 汇总
 * 敏感调用,再据此判定风险。
 */
public class InjectAnalyzer implements Analyzer {

    /** 常见事件监听注解的描述符(兼容 Bukkit/Spigot/Paper)。 */
    private static final List<String> EVENT_HANDLER_ANNOTATIONS = List.of(
            "Lorg/bukkit/event/EventHandler;",
            "Lnet/md_5/bungee/event/EventHandler;"   // BungeeCord
    );

    /** 过程间追踪最大深度,防止递归爆炸。 */
    private static final int MAX_DEPTH = 6;

    @Override
    public String name() {
        return "Inject";
    }

    @Override
    public void analyze(ClassNode cn, ScanReport report) {
        if (cn.methods == null) {
            return;
        }
        // 本类方法索引:name+desc -> MethodNode,用于过程间跟进
        Map<String, MethodNode> methodIndex = new HashMap<>();
        for (MethodNode mn : cn.methods) {
            methodIndex.put(mn.name + mn.desc, mn);
        }

        for (MethodNode mn : cn.methods) {
            boolean isEvent = isEventHandler(mn);
            MethodFeature feature = new MethodFeature(cn.name, mn.name, mn.desc);
            feature.setEventHandler(isEvent);
            if (isEvent) {
                feature.setEventType(firstParamType(mn.desc));
            }

            // 过程间收集:事件方法沿本类调用链深度跟进(根治拆分到私有方法的漏报);
            // 非事件方法只看自身直接调用(避免与事件路径重复报告、抑制噪声)
            int maxDepth = isEvent ? MAX_DEPTH : 0;
            collectCallsInterprocedural(cn, mn, methodIndex, feature,
                    new HashSet<>(), 0, null, maxDepth);

            if (feature.hasCalls()) {
                report.addFeature(feature);
                evaluate(cn, mn, feature, isEvent, report);
            }
        }
    }

    /**
     * 过程间收集敏感调用。遇到本类方法调用则递归跟进,并记录到达路径 via;
     * 遇到外部敏感 API 则登记为 CallSite。
     *
     * @param via 到达当前方法的本类方法名(顶层为 null)
     */
    private void collectCallsInterprocedural(ClassNode cn, MethodNode mn,
                                             Map<String, MethodNode> methodIndex,
                                             MethodFeature feature,
                                             Set<String> visited, int depth, String via,
                                             int maxDepth) {
        if (mn.instructions == null || depth > maxDepth) {
            return;
        }
        String key = mn.name + mn.desc;
        if (!visited.add(key)) {
            return; // 防环
        }

        for (AbstractInsnNode insn : mn.instructions) {
            if (!(insn instanceof MethodInsnNode call)) {
                continue;
            }
            // 命中敏感签名 → 登记
            boolean interesting = InjectSignatures.isStateMutator(call.name)
                    || InjectSignatures.isCommandExecutor(call.name)
                    || InjectSignatures.isMessaging(call.name);
            if (interesting) {
                int line = AsmUtil.lineOf(insn);
                String argSource = ArgSourceHeuristic.classify(insn).name();
                // 命令执行类调用额外判定执行者身份(控制台/玩家等)
                String executor = InjectSignatures.isCommandExecutor(call.name)
                        ? ExecutorHeuristic.classify(insn) : null;
                feature.addCall(new MethodFeature.CallSite(
                        call.owner, call.name, call.desc, line, argSource, via, executor));
                continue;
            }
            // 调用的是本类的另一个方法 → 过程间跟进
            if (call.owner.equals(cn.name)) {
                MethodNode callee = methodIndex.get(call.name + call.desc);
                if (callee != null) {
                    String nextVia = via == null ? call.name : via + "→" + call.name;
                    collectCallsInterprocedural(cn, callee, methodIndex, feature,
                            visited, depth + 1, nextVia, maxDepth);
                }
            }
        }
        visited.remove(key);
    }

    /**
     * 基于汇总后的调用序列裁定风险并产出 Finding。
     * 覆盖两类提权:
     *  1) 临时提权后恢复(setOp -> 操作 -> setOp)由 PrivilegePattern 处理
     *  2) 永久提权或授权(setOp(true)、授予 luckperms 通配/OP 权限的命令)本方法直接判定
     */
    private void evaluate(ClassNode cn, MethodNode mn, MethodFeature feature,
                          boolean isEvent, ScanReport report) {
        // 模式 1:临时提权后恢复
        PrivilegePattern.Match match = PrivilegePattern.detect(feature);
        if (match.matched) {
            report.addFinding(new Finding(
                    Finding.Source.INJECT, "PRIVILEGE_ESCALATION",
                    isEvent ? RiskLevel.CRITICAL : RiskLevel.HIGH,
                    cn.name, mn.name, mn.desc, match.opTrueLine,
                    (isEvent ? "[事件处理] " : "") + match.detail));
            return;
        }

        // 模式 2:提权/授权/命令执行效果
        boolean hasSetOp = false;
        boolean hasCommand = false;
        int evidenceLine = -1;
        String viaPath = null;
        // 命令执行的最危险组合标记
        boolean consoleExec = false;      // 以控制台身份执行
        boolean dynamicCmdArg = false;    // 命令内容来自动态输入(疑似玩家可控)
        String cmdExecutor = null;
        for (MethodFeature.CallSite c : feature.getCalls()) {
            if (InjectSignatures.SET_OP.equals(c.name)) {
                hasSetOp = true;
                if (evidenceLine < 0) { evidenceLine = c.lineNumber; viaPath = c.via; }
            }
            if (InjectSignatures.isCommandExecutor(c.name)) {
                hasCommand = true;
                if (evidenceLine < 0) { evidenceLine = c.lineNumber; viaPath = c.via; }
                if (ExecutorHeuristic.CONSOLE.equals(c.executor)) {
                    consoleExec = true;
                    cmdExecutor = c.executor;
                } else if (cmdExecutor == null) {
                    cmdExecutor = c.executor;
                }
                // 命令参数来自动态源(方法参数/字段/其他返回值)——疑似玩家可控
                if ("DYNAMIC".equals(c.argSource)) {
                    dynamicCmdArg = true;
                }
            }
        }

        // 优先处理最危险模式:控制台身份 + 动态命令参数 = 命令执行后门
        //（不可信输入 → 以最高权限执行任意命令)
        if (hasCommand && consoleExec && dynamicCmdArg) {
            report.addFinding(new Finding(
                    Finding.Source.INJECT, "COMMAND_INJECTION",
                    RiskLevel.CRITICAL, cn.name, mn.name, mn.desc, evidenceLine,
                    (isEvent ? "[事件处理] " : "")
                            + "以控制台身份执行内容可控的命令(疑似命令执行后门:不可信输入→最高权限执行)"
                            + (viaPath != null ? "(经 " + viaPath + " 间接触发)" : "")));
            return;
        }

        if (hasSetOp || hasCommand) {
            // 事件触发路径下的提权/命令执行:高危;由事件间接(经私有方法)触发尤其可疑
            RiskLevel risk;
            String desc;
            if (isEvent && hasSetOp && hasCommand) {
                risk = RiskLevel.CRITICAL;
                desc = "事件触发下同时进行 OP 提权与命令执行";
            } else if (isEvent && hasSetOp) {
                risk = RiskLevel.CRITICAL;
                desc = "事件触发下调用 setOp 提权(可能后门)";
            } else if (consoleExec && dynamicCmdArg) {
                // 非事件但仍是控制台+动态参数(如命令处理器):高危
                risk = RiskLevel.CRITICAL;
                desc = "以控制台身份执行内容可控的命令(疑似命令执行后门)";
            } else if (consoleExec) {
                risk = RiskLevel.HIGH;
                desc = "以控制台身份执行命令";
            } else if (dynamicCmdArg && hasCommand) {
                risk = RiskLevel.HIGH;
                desc = "执行内容来自动态输入的命令(参数疑似外部可控)";
            } else if (isEvent && hasCommand) {
                risk = RiskLevel.HIGH;
                desc = "事件触发下执行命令(可能为隐蔽授权/管理操作)";
            } else if (hasSetOp) {
                risk = RiskLevel.HIGH;
                desc = "调用 setOp 修改 OP 权限";
            } else {
                risk = RiskLevel.MEDIUM;
                desc = "以编程方式执行命令";
            }
            String execNote = cmdExecutor != null && !ExecutorHeuristic.UNKNOWN.equals(cmdExecutor)
                    ? "[执行身份=" + cmdExecutor + "]" : "";
            String viaNote = viaPath != null ? "(经私有方法 " + viaPath + " 间接触发)" : "";
            report.addFinding(new Finding(
                    Finding.Source.INJECT, "PRIVILEGE_ESCALATION",
                    risk, cn.name, mn.name, mn.desc, evidenceLine,
                    (isEvent ? "[事件处理] " : "") + desc + execNote + viaNote));
        }
    }

    private boolean isEventHandler(MethodNode mn) {
        List<AnnotationNode> anns = new ArrayList<>();
        if (mn.visibleAnnotations != null) {
            anns.addAll(mn.visibleAnnotations);
        }
        if (mn.invisibleAnnotations != null) {
            anns.addAll(mn.invisibleAnnotations);
        }
        for (AnnotationNode an : anns) {
            if (EVENT_HANDLER_ANNOTATIONS.contains(an.desc)) {
                return true;
            }
        }
        return false;
    }

    /** 取方法描述符的第一个参数类型简名,作为“监听的事件”。 */
    private String firstParamType(String desc) {
        Type[] args = Type.getArgumentTypes(desc);
        if (args.length == 0) {
            return null;
        }
        return AsmUtil.simpleName(args[0].getInternalName());
    }
}
