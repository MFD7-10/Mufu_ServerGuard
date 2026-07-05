package org.nft_server.report;

import org.nft_server.model.RiskLevel;

/**
 * 控制台 ANSI 颜色工具。
 *
 * 通过 {@code NO_COLOR} 环境变量或非交互场景可关闭。Windows 10+ 的
 * 现代终端(Windows Terminal / IDEA 运行窗口)默认支持 ANSI。
 */
public final class Ansi {

    private static final boolean ENABLED = colorSupported();

    static final String RESET = "[0m";
    static final String BOLD = "[1m";
    static final String DIM = "[2m";

    static final String RED = "[31m";
    static final String GREEN = "[32m";
    static final String YELLOW = "[33m";
    static final String BLUE = "[34m";
    static final String CYAN = "[36m";
    static final String GRAY = "[90m";
    static final String RED_BG = "[41;97m";

    private Ansi() {
    }

    private static boolean colorSupported() {
        // 显式开关优先
        if (System.getenv("NO_COLOR") != null) {
            return false;   // 遵循 NO_COLOR 约定
        }
        if ("1".equals(System.getenv("FORCE_COLOR"))) {
            return true;    // 需要时强制开启
        }
        // 保守策略:仅在明确支持 ANSI 的终端开启,避免传统 Windows cmd 下乱码。
        // (System.console() 在 cmd 下也非 null 但不解析 ANSI,故不作为依据)
        String term = System.getenv("TERM");
        return System.getenv("WT_SESSION") != null            // Windows Terminal
                || System.getenv("WSLENV") != null            // WSL
                || (term != null && term.contains("xterm"))   // 类 Unix 终端
                || "true".equals(System.getenv("ConEmuANSI")); // ConEmu
    }

    public static String paint(String s, String color) {
        return ENABLED ? color + s + RESET : s;
    }

    /** 按风险等级着色一段文本。 */
    public static String risk(RiskLevel level, String s) {
        if (!ENABLED) {
            return s;
        }
        String color = switch (level) {
            case CRITICAL -> RED_BG + BOLD;
            case HIGH -> RED + BOLD;
            case MEDIUM -> YELLOW;
            case LOW -> CYAN;
            case INFO -> GRAY;
        };
        return color + s + RESET;
    }

    public static String bold(String s) {
        return paint(s, BOLD);
    }

    public static String dim(String s) {
        return paint(s, DIM);
    }

    public static String cyan(String s) {
        return paint(s, CYAN);
    }

    public static String green(String s) {
        return paint(s, GREEN);
    }
}
