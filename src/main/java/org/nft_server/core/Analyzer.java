package org.nft_server.core;

import org.nft_server.model.ScanReport;
import org.objectweb.asm.tree.ClassNode;

/**
 * 分析器接口。每个模块(Inject / SecMan)实现之,
 * 对单个 {@link ClassNode} 做分析并把结果写入 {@link ScanReport}。
 */
public interface Analyzer {

    /**
     * @param classNode 已解析的类
     * @param report    写入 Finding / MethodFeature 的目标报告
     */
    void analyze(ClassNode classNode, ScanReport report);

    /** 模块名称,用于日志。 */
    String name();
}
