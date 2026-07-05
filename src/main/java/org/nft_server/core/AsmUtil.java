package org.nft_server.core;

import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.LineNumberNode;

/**
 * ASM 相关小工具。
 */
public final class AsmUtil {

    private AsmUtil() {
    }

    /**
     * 从给定指令向前回溯,找到最近的行号(LineNumberNode)。
     * 无调试信息时返回 -1。
     */
    public static int lineOf(AbstractInsnNode insn) {
        AbstractInsnNode cur = insn;
        while (cur != null) {
            if (cur instanceof LineNumberNode ln) {
                return ln.line;
            }
            cur = cur.getPrevious();
        }
        return -1;
    }

    /**
     * 内部类名(org/bukkit/entity/Player)转可读简名(Player)。
     */
    public static String simpleName(String internalName) {
        if (internalName == null) {
            return "";
        }
        int slash = internalName.lastIndexOf('/');
        String s = slash >= 0 ? internalName.substring(slash + 1) : internalName;
        int dollar = s.lastIndexOf('$');
        return dollar >= 0 ? s.substring(dollar + 1) : s;
    }
}
