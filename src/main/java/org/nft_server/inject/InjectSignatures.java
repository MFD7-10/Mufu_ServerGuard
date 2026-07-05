package org.nft_server.inject;

import java.util.Map;
import java.util.Set;

/**
 * Inject 模块关注的“效果类”调用定义。
 * 借鉴 MCG 的思路:关注事件处理里对玩家/服务器状态的<b>实际改动</b>,
 * 而非泛泛的可疑 API。
 */
public final class InjectSignatures {

    private InjectSignatures() {
    }

    /** 方法名 -> 效果描述。用方法名匹配以兼容混淆后仍调用 Bukkit API 的情况。 */
    public static final Map<String, String> STATE_MUTATORS = Map.ofEntries(
            Map.entry("setOp", "提升/取消 OP 权限"),
            Map.entry("addAttachment", "动态授予权限(PermissionAttachment)"),
            Map.entry("setGameMode", "修改游戏模式"),
            Map.entry("setAllowFlight", "允许飞行"),
            Map.entry("setFlying", "设置飞行状态"),
            Map.entry("setWhitelisted", "修改白名单状态"),
            Map.entry("setBanned", "修改封禁状态"),
            Map.entry("teleport", "传送玩家"),
            Map.entry("setHealth", "修改生命值"),
            Map.entry("setFoodLevel", "修改饥饿值")
    );

    /** 命令执行类调用(方法名)。 */
    public static final Set<String> COMMAND_EXECUTORS = Set.of(
            "dispatchCommand",   // Bukkit.dispatchCommand(sender, cmd)
            "performCommand",    // player.performCommand(cmd)
            "chat"               // player.chat("/cmd") —— 也可能触发命令
    );

    /** 消息发送类(单独较低风险,但常与提权配合,用于确认“效果”)。 */
    public static final Set<String> MESSAGING = Set.of(
            "sendMessage",
            "sendRawMessage"
    );

    /** OP 状态设置方法名(提权模式核心)。 */
    public static final String SET_OP = "setOp";

    public static boolean isStateMutator(String method) {
        return STATE_MUTATORS.containsKey(method);
    }

    public static boolean isCommandExecutor(String method) {
        return COMMAND_EXECUTORS.contains(method);
    }

    public static boolean isMessaging(String method) {
        return MESSAGING.contains(method);
    }
}
