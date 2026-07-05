package org.nft_server.secman;

import org.nft_server.core.Analyzer;
import org.nft_server.core.AsmUtil;
import org.nft_server.dataflow.ArgSourceHeuristic;
import org.nft_server.model.Finding;
import org.nft_server.model.RiskLevel;
import org.nft_server.model.ScanReport;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * SecMan 模块分析器。
 *
 * 扫描每个方法的指令,匹配 {@link DangerousCallTable} 中的危险资源访问
 * (文件 / 网络 / 进程 / 反射 / Unsafe / 动态类定义),并结合
 * {@link ArgSourceHeuristic} 判定参数来源以调整风险。
 *
 * 参数来自动态源(玩家输入/远程数据)时,危险调用的风险等级上调一档,
 * 因为这更接近可被外部触发的攻击面。
 */
public class SecManAnalyzer implements Analyzer {

    @Override
    public String name() {
        return "SecMan";
    }

    @Override
    public void analyze(ClassNode cn, ScanReport report) {
        if (cn.methods == null) {
            return;
        }

        // 加固器指纹优先:若本类是已知加固器的 native 加载器(如 jnic 的 JNICLoader),
        // 则“释放文件 + System.load”是加固产物的<b>普遍特征而非恶意特征</b>。
        // 此时收敛为一条中性提示(MEDIUM/不可分析),不逐条报高危、更不判后门。
        PackerSignature.Packer packer = PackerSignature.identify(cn.name);
        if (packer != null) {
            report.addFinding(new Finding(
                    Finding.Source.SECMAN,
                    "PACKED_UNANALYZABLE",
                    RiskLevel.MEDIUM,
                    cn.name, "<clinit>", "",
                    -1,
                    "检测到已知加固器指纹:" + packer.display + "。"
                            + "该工具会把任意插件(正常/恶意)统一编译为 native 库并在运行时释放加载,"
                            + "核心逻辑位于 native 层,字节码分析无法判定善恶。"
                            + "结论:不可静态分析,如需确认请在沙箱运行或逆向 native 库。"));
            return; // 不再对加固器壳类逐条报高危,避免误伤正常插件
        }

        // 类级组合检测:是否同时存在“文件写入”与“native 库加载”
        boolean sawFileWrite = false;
        boolean sawNativeLoad = false;
        int nativeLoadLine = -1;
        String nativeLoadMethod = null;

        for (MethodNode mn : cn.methods) {
            if (mn.instructions == null) {
                continue;
            }
            for (AbstractInsnNode insn : mn.instructions) {
                if (!(insn instanceof MethodInsnNode call)) {
                    continue;
                }
                DangerousCallTable.Rule rule = DangerousCallTable.match(call.owner, call.name);
                if (rule == null) {
                    continue;
                }

                int line = AsmUtil.lineOf(insn);
                ArgSourceHeuristic.Source argSource = ArgSourceHeuristic.classify(insn);
                RiskLevel risk = adjustRisk(rule.category.baseline(), argSource);

                // 记录组合模式线索
                if (rule.category == DangerCategory.NATIVE_LOADING) {
                    sawNativeLoad = true;
                    nativeLoadLine = line;
                    nativeLoadMethod = mn.name;
                } else if (rule.category == DangerCategory.FILE && isWriteOrDelete(call.name)) {
                    sawFileWrite = true;
                }

                String evidence = String.format(
                        "%s: %s.%s (%s) 参数来源=%s",
                        rule.category.display(),
                        AsmUtil.simpleName(call.owner),
                        call.name,
                        rule.description,
                        argSource);

                report.addFinding(new Finding(
                        Finding.Source.SECMAN,
                        rule.category.name(),
                        risk,
                        cn.name, mn.name, mn.desc,
                        line,
                        evidence));
            }
        }

        // 组合模式:同类内“释放文件 + 加载 native 库”。
        // 这是 native 加固与 native 后门的<b>共同</b>手法,字节码层无法区分善恶,
        // 因此不武断判 CRITICAL。类名形似通用 native 加载器时(疑似加固产物)更保守。
        if (sawFileWrite && sawNativeLoad) {
            boolean looksLikeLoader = PackerSignature.looksLikeNativeLoader(cn.name);
            RiskLevel risk = looksLikeLoader ? RiskLevel.MEDIUM : RiskLevel.HIGH;
            String note = looksLikeLoader
                    ? "(类名形似 native 加载器,疑似加固产物;加固与后门共用此手法,无法静态判定善恶)"
                    : "(未知来源,建议重点排查)";
            report.addFinding(new Finding(
                    Finding.Source.SECMAN,
                    "NATIVE_DROP_LOAD",
                    risk,
                    cn.name, nativeLoadMethod, "",
                    nativeLoadLine,
                    "组合模式:同类内先释放文件再 System.load 加载 native 库。"
                            + "核心逻辑位于 native 库,字节码分析无法覆盖,"
                            + "需沙箱运行或逆向 native 库确认性质。" + note));
        }
    }

    /** 是否为文件写入/删除类操作(释放 payload 的迹象)。 */
    private boolean isWriteOrDelete(String method) {
        return "<init>".equals(method)          // FileOutputStream.<init>
                || "write".equals(method)
                || "copy".equals(method)
                || "newOutputStream".equals(method)
                || "delete".equals(method)
                || "deleteOnExit".equals(method)
                || "deleteIfExists".equals(method);
    }

    /**
     * 动态来源的参数使危险调用更可疑,风险上调一档;
     * 但 CLASSLOADING 已是 CRITICAL,不再上调。
     */
    private RiskLevel adjustRisk(RiskLevel baseline, ArgSourceHeuristic.Source src) {
        if (src == ArgSourceHeuristic.Source.DYNAMIC && baseline.weight() < RiskLevel.CRITICAL.weight()) {
            return bump(baseline);
        }
        return baseline;
    }

    private RiskLevel bump(RiskLevel r) {
        return switch (r) {
            case INFO -> RiskLevel.LOW;
            case LOW -> RiskLevel.MEDIUM;
            case MEDIUM -> RiskLevel.HIGH;
            case HIGH -> RiskLevel.CRITICAL;
            case CRITICAL -> RiskLevel.CRITICAL;
        };
    }
}
