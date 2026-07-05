package org.nft_server.secman;

import org.nft_server.model.RiskLevel;

/**
 * 危险资源访问的分类。每类附带一个基线风险等级。
 */
public enum DangerCategory {

    FILE("文件 IO", RiskLevel.MEDIUM),
    NETWORK("网络访问", RiskLevel.MEDIUM),
    PROCESS("进程创建", RiskLevel.HIGH),
    REFLECTION("反射调用", RiskLevel.MEDIUM),
    UNSAFE("底层/Unsafe", RiskLevel.HIGH),
    CLASSLOADING("动态类加载/定义", RiskLevel.CRITICAL),
    NATIVE_LOADING("本地库(JNI)加载", RiskLevel.HIGH);

    private final String display;
    private final RiskLevel baseline;

    DangerCategory(String display, RiskLevel baseline) {
        this.display = display;
        this.baseline = baseline;
    }

    public String display() {
        return display;
    }

    public RiskLevel baseline() {
        return baseline;
    }
}
