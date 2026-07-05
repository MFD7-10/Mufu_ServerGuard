package org.nft_server.core;

import org.nft_server.model.ScanReport;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * 扫描协调器:JAR → ASM ClassNode → 分发给各 {@link Analyzer}。
 * 使用 asm-tree 的 ClassNode(而非纯 Visitor),便于 Inject 模块
 * 对指令序列做前后文的模式匹配。
 */
public class ClassAnalyzer {

    private final JarScanner jarScanner = new JarScanner();
    private final List<Analyzer> analyzers = new ArrayList<>();

    public ClassAnalyzer register(Analyzer analyzer) {
        analyzers.add(analyzer);
        return this;
    }

    /**
     * 扫描单个 JAR,返回聚合报告。
     */
    public ScanReport analyzeJar(String jarPath) throws IOException {
        ScanReport report = new ScanReport(jarPath);
        List<JarScanner.ClassEntry> entries = jarScanner.scan(jarPath);
        report.setClassCount(entries.size());

        int methodTotal = 0;
        for (JarScanner.ClassEntry entry : entries) {
            ClassNode cn;
            try {
                cn = parse(entry.bytes);
            } catch (Exception e) {
                // 单个类解析失败不应中断整体扫描(可能是加壳/损坏/超新版本字节码)
                report.addError("解析失败: " + entry.entryName + " -> " + e.getMessage());
                continue;
            }
            methodTotal += cn.methods == null ? 0 : cn.methods.size();
            for (Analyzer analyzer : analyzers) {
                try {
                    analyzer.analyze(cn, report);
                } catch (Exception e) {
                    report.addError(analyzer.name() + " 分析 " + cn.name + " 出错: " + e.getMessage());
                }
            }
        }
        report.setMethodCount(methodTotal);
        return report;
    }

    /**
     * 解析字节码为 ClassNode。SKIP_FRAMES 加速(我们不需要栈帧),
     * 但保留调试信息以便映射行号。
     */
    private ClassNode parse(byte[] bytes) {
        ClassReader cr = new ClassReader(bytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, ClassReader.SKIP_FRAMES);
        return cn;
    }
}
