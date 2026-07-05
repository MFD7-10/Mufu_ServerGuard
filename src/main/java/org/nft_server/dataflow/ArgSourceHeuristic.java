package org.nft_server.dataflow;

import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.Opcodes;

/**
 * 轻量参数来源启发式。
 *
 * 不做完整的数据流/污点分析(那需要构建 SSA 或抽象解释),而是对
 * 一次方法调用之前的“最近入栈来源”做粗粒度判断,区分:
 *  - CONSTANT: 参数来自 LDC 常量,相对可控/可读,风险较低
 *  - DYNAMIC:  参数来自方法参数(ALOAD)、字段读取(GETFIELD/GETSTATIC)
 *              或其他方法返回值——可能源自玩家输入/远程数据,更可疑
 *  - UNKNOWN:  无法判断
 *
 * 精确的污点传播留给 AI 结合上下文判断。
 */
public final class ArgSourceHeuristic {

    public enum Source {
        CONSTANT,
        DYNAMIC,
        UNKNOWN
    }

    private ArgSourceHeuristic() {
    }

    /**
     * 向前回溯若干条指令,粗略推断调用点入参的主要来源。
     * 这里采用简单策略:找调用指令之前最近的“取值型”指令。
     */
    public static Source classify(AbstractInsnNode callInsn) {
        AbstractInsnNode cur = callInsn.getPrevious();
        int guard = 0;
        while (cur != null && guard++ < 24) {
            if (cur instanceof LdcInsnNode) {
                return Source.CONSTANT;
            }
            if (cur instanceof VarInsnNode v) {
                // xLOAD 除 this(slot 0 的 ALOAD 常为 this)外多为方法参数/局部
                if (v.getOpcode() == Opcodes.ALOAD && v.var == 0) {
                    // 可能是 this,继续向前找更有意义的来源
                    cur = cur.getPrevious();
                    continue;
                }
                return Source.DYNAMIC;
            }
            if (cur instanceof FieldInsnNode) {
                return Source.DYNAMIC;
            }
            if (cur instanceof MethodInsnNode) {
                // 参数来自另一个方法的返回值(如 event.getMessage())——动态
                return Source.DYNAMIC;
            }
            cur = cur.getPrevious();
        }
        return Source.UNKNOWN;
    }
}
