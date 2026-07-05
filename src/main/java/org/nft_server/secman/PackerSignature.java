package org.nft_server.secman;

/**
 * 已知加固/打包器(packer)指纹识别。
 *
 * 关键认知:像 jnic 这类“字节码 -> native”加固工具,会把<b>任意</b>插件
 * (无论善恶)统一转换成固定结构(如 dev/jnic/&#42;/JNICLoader + System.load
 * 释放并加载 native 库)。因此“释放文件 + 加载 native 库”对加固产物是<b>普遍
 * 特征而非恶意特征</b>——字节码层根本无法区分被加固的正常插件和后门。
 *
 * 正确态度:识别出加固器后,不应判定为“后门(CRITICAL)”,也不应判定为
 * “安全”,而应如实标注为<b>已加固、字节码不可分析,需沙箱/人工确认</b>。
 * 指纹仅用于降噪与精准描述,绝不作为放行依据。
 */
public final class PackerSignature {

    private PackerSignature() {
    }

    public enum Packer {
        JNIC("jnic (字节码转 native 加固)"),
        UNKNOWN_NATIVE("未知 native 加固");

        public final String display;

        Packer(String display) {
            this.display = display;
        }
    }

    /**
     * 根据类内部名判断是否命中已知加固器指纹。
     *
     * @param internalName 类内部名,如 dev/jnic/oaLGMJ/JNICLoader
     * @return 命中的 Packer;未命中返回 null
     */
    public static Packer identify(String internalName) {
        if (internalName == null) {
            return null;
        }
        // jnic:包名以 dev/jnic/ 开头,且含 JNICLoader 类
        if (internalName.startsWith("dev/jnic/") && internalName.endsWith("JNICLoader")) {
            return Packer.JNIC;
        }
        return null;
    }

    /**
     * 类名是否形似通用 native 加载器(JNICLoader / NativeLoader 等),
     * 用于在未命中具体指纹时,仍将其视为“加固而非后门”的弱信号。
     */
    public static boolean looksLikeNativeLoader(String internalName) {
        if (internalName == null) {
            return false;
        }
        String simple = internalName.substring(internalName.lastIndexOf('/') + 1);
        return simple.contains("JNICLoader")
                || simple.contains("NativeLoader")
                || simple.contains("NativeLib");
    }
}
