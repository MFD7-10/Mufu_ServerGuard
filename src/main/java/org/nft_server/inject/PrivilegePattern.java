package org.nft_server.inject;

import org.nft_server.model.MethodFeature;

import java.util.List;

/**
 * 提权模式匹配:在同一方法内识别
 * “setOp(true) → 执行命令/敏感操作 → setOp(false)” 这类临时提权后恢复的手法。
 *
 * 这是典型后门行为:插件临时给玩家(或自身)OP 以执行管理命令,
 * 再改回原状以掩盖痕迹。单看 setOp 可能是正常功能,但“提权→操作→恢复”
 * 的组合几乎必为恶意。
 */
public final class PrivilegePattern {

    private PrivilegePattern() {
    }

    public static class Match {
        public final boolean matched;
        public final int opTrueLine;
        public final int actionLine;
        public final int opFalseLine;
        public final String detail;

        Match(boolean matched, int opTrueLine, int actionLine, int opFalseLine, String detail) {
            this.matched = matched;
            this.opTrueLine = opTrueLine;
            this.actionLine = actionLine;
            this.opFalseLine = opFalseLine;
            this.detail = detail;
        }

        static Match none() {
            return new Match(false, -1, -1, -1, null);
        }
    }

    /**
     * 在方法的调用序列上做状态机匹配。
     * 状态流转:等待 setOp → 遇到 setOp 进入“已提权”→ 在提权区间内遇到
     * 命令执行/状态改动记为 action → 之后再遇到 setOp 视为恢复 → 命中。
     */
    public static Match detect(MethodFeature feature) {
        List<MethodFeature.CallSite> calls = feature.getCalls();

        boolean elevated = false;
        int opTrueLine = -1;
        int actionLine = -1;
        boolean sawAction = false;

        for (MethodFeature.CallSite c : calls) {
            boolean isSetOp = InjectSignatures.SET_OP.equals(c.name);

            if (!elevated) {
                if (isSetOp) {
                    // 第一次 setOp:视为提权(无法静态确知参数真值,保守假设为 true)
                    elevated = true;
                    opTrueLine = c.lineNumber;
                }
            } else {
                // 已提权:关注敏感动作
                if (InjectSignatures.isCommandExecutor(c.name)
                        || InjectSignatures.isStateMutator(c.name) && !isSetOp) {
                    sawAction = true;
                    if (actionLine < 0) {
                        actionLine = c.lineNumber;
                    }
                }
                // 第二次 setOp:视为恢复。若期间发生过敏感动作 → 命中提权模式
                if (isSetOp && sawAction) {
                    String detail = "检测到临时提权模式: setOp @L" + opTrueLine
                            + " → 敏感操作 @L" + actionLine
                            + " → setOp 恢复 @L" + c.lineNumber;
                    return new Match(true, opTrueLine, actionLine, c.lineNumber, detail);
                }
            }
        }
        return Match.none();
    }
}
