package org.nft_server.inject;

import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;

/**
 * 命令执行者身份启发式。
 *
 * 针对 Bukkit.dispatchCommand(sender, cmd) / player.performCommand(cmd) 等调用,
 * 向前回溯指令,粗略判断“以谁的身份执行命令”:
 *  - CONSOLE: getConsoleSender() —— 控制台,等于服务器最高权限,最危险
 *  - OP:      被判定为已提权的发送者(少见,保守)
 *  - PLAYER:  普通玩家/发送者
 *  - UNKNOWN: 无法判断
 *
 * “以控制台身份执行 + 命令内容来自玩家输入”是典型命令执行后门。
 */
public final class ExecutorHeuristic {

    public static final String CONSOLE = "CONSOLE";
    public static final String OP = "OP";
    public static final String PLAYER = "PLAYER";
    public static final String UNKNOWN = "UNKNOWN";

    private ExecutorHeuristic() {
    }

    /**
     * 判定命令执行者身份。仅对命令执行类调用有意义。
     */
    public static String classify(AbstractInsnNode callInsn) {
        // performCommand / chat 是 player 自身发起
        if (callInsn instanceof MethodInsnNode mi) {
            if ("performCommand".equals(mi.name) || "chat".equals(mi.name)) {
                return PLAYER;
            }
        }
        // dispatchCommand(sender, cmd):向前回溯,找 sender 来源
        AbstractInsnNode cur = callInsn.getPrevious();
        int guard = 0;
        while (cur != null && guard++ < 40) {
            if (cur instanceof MethodInsnNode mi) {
                String n = mi.name;
                if ("getConsoleSender".equals(n)) {
                    return CONSOLE;
                }
                if ("getServer".equals(n) || "getPlugin".equals(n)) {
                    // 继续回溯,这些是链式调用中间节点
                    cur = cur.getPrevious();
                    continue;
                }
                if ("getPlayer".equals(n) || "getSender".equals(n)) {
                    return PLAYER;
                }
            }
            cur = cur.getPrevious();
        }
        return UNKNOWN;
    }
}
