package org.nft_server.agent;

/**
 * 归因器:一次网络出口发生时,判断"是哪个插件/哪段业务代码"发起的。
 *
 * 做法:抓当前线程调用栈,自顶向下跳过 JDK 与 Agent 自身的帧,找到第一个业务帧
 * (第三方/插件类),再通过其 ClassLoader 尝试映射到具体 Bukkit 插件名。
 *
 * Bukkit 的插件由 PluginClassLoader 加载,可反射取到插件描述(getPlugin/getName)。
 * 用反射避免对 Bukkit API 的编译期依赖(Agent 要能独立运行)。
 */
public final class StackAttributor {

    /** 归因结果。 */
    public static final class Attribution {
        public final String plugin;    // 插件名;未知为 "?"
        public final String topClass;  // 发起调用的业务类全名

        Attribution(String plugin, String topClass) {
            this.plugin = plugin;
            this.topClass = topClass;
        }
    }

    private static final Attribution UNKNOWN = new Attribution("?", "?");

    /** 跳过这些前缀的栈帧(JDK 内部 + Agent 自身)。 */
    private static final String[] SKIP_PREFIXES = {
            "java.", "javax.", "jdk.", "sun.", "com.sun.",
            "org.nft_server.agent."
    };

    private StackAttributor() {
    }

    public static Attribution attribute() {
        StackTraceElement[] stack = Thread.currentThread().getStackTrace();
        for (StackTraceElement e : stack) {
            String cls = e.getClassName();
            if (isSkipped(cls)) {
                continue;
            }
            // 找到第一个业务帧
            String plugin = resolvePlugin(cls);
            return new Attribution(plugin, cls);
        }
        return UNKNOWN;
    }

    private static boolean isSkipped(String cls) {
        for (String p : SKIP_PREFIXES) {
            if (cls.startsWith(p)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 通过类的 ClassLoader 反射尝试取 Bukkit 插件名。
     * 失败则返回该类的顶层包名作为近似标识。
     */
    private static String resolvePlugin(String className) {
        try {
            Class<?> c = Class.forName(className, false, ClassLoader.getSystemClassLoader());
            ClassLoader cl = c.getClassLoader();
            if (cl == null) {
                return packageHint(className);
            }
            // Bukkit PluginClassLoader: 反射 getPlugin().getName() 或 getName()
            String byLoader = tryBukkitPluginName(cl);
            if (byLoader != null) {
                return byLoader;
            }
            return packageHint(className);
        } catch (Throwable t) {
            return packageHint(className);
        }
    }

    private static String tryBukkitPluginName(ClassLoader cl) {
        String loaderClass = cl.getClass().getName();
        if (!loaderClass.contains("PluginClassLoader")) {
            return null;
        }
        // 尝试 getPlugin() -> JavaPlugin.getName()
        try {
            var m = cl.getClass().getMethod("getPlugin");
            m.setAccessible(true);
            Object plugin = m.invoke(cl);
            if (plugin != null) {
                var getName = plugin.getClass().getMethod("getName");
                Object name = getName.invoke(plugin);
                if (name != null) {
                    return String.valueOf(name);
                }
            }
        } catch (Throwable ignored) {
            // 换下一种
        }
        return "插件(" + loaderClass + ")";
    }

    /** 取前两段包名作为近似来源标识,如 dev.jnic。 */
    private static String packageHint(String className) {
        int p1 = className.indexOf('.');
        if (p1 < 0) {
            return className;
        }
        int p2 = className.indexOf('.', p1 + 1);
        return p2 < 0 ? className.substring(0, p1) : className.substring(0, p2);
    }
}
