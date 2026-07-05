package org.nft_server.secman;

import java.util.ArrayList;
import java.util.List;

/**
 * 数据驱动的危险调用规则表。新增检测规则只需在此追加条目。
 *
 * 匹配维度:
 *  - owner:  被调用方法的宿主类内部名(前缀匹配,兼容子类/内部类)
 *  - method: 方法名(可为 null 表示该 owner 下任意方法都命中)
 */
public final class DangerousCallTable {

    /**
     * 一条规则。
     */
    public static class Rule {
        public final String ownerPrefix;   // 内部名前缀,如 java/lang/Runtime
        public final String method;        // 方法名,null = 任意
        public final DangerCategory category;
        public final String description;

        public Rule(String ownerPrefix, String method, DangerCategory category, String description) {
            this.ownerPrefix = ownerPrefix;
            this.method = method;
            this.category = category;
            this.description = description;
        }

        public boolean matches(String owner, String name) {
            if (owner == null || !owner.startsWith(ownerPrefix)) {
                return false;
            }
            return method == null || method.equals(name);
        }
    }

    private static final List<Rule> RULES = new ArrayList<>();

    static {
        // ---- 文件 IO ----
        add("java/io/FileInputStream", "<init>", DangerCategory.FILE, "打开文件读取");
        add("java/io/FileOutputStream", "<init>", DangerCategory.FILE, "打开文件写入");
        add("java/io/RandomAccessFile", "<init>", DangerCategory.FILE, "随机读写文件");
        add("java/nio/file/Files", "copy", DangerCategory.FILE, "复制文件");
        add("java/nio/file/Files", "delete", DangerCategory.FILE, "删除文件");
        add("java/nio/file/Files", "write", DangerCategory.FILE, "写入文件");
        add("java/nio/file/Files", "newOutputStream", DangerCategory.FILE, "打开输出流");
        add("java/nio/file/Files", "deleteIfExists", DangerCategory.FILE, "删除文件");
        add("java/io/File", "delete", DangerCategory.FILE, "删除文件/目录");
        add("java/io/File", "deleteOnExit", DangerCategory.FILE, "退出时删除文件");
        add("org/apache/commons/io/FileUtils", "deleteDirectory", DangerCategory.FILE, "递归删除目录");

        // ---- 网络 ----
        add("java/net/URL", "openConnection", DangerCategory.NETWORK, "打开 URL 连接");
        add("java/net/URL", "openStream", DangerCategory.NETWORK, "打开 URL 输入流");
        add("java/net/Socket", "<init>", DangerCategory.NETWORK, "建立 TCP 连接");
        add("java/net/HttpURLConnection", null, DangerCategory.NETWORK, "HTTP 请求");
        add("java/net/http/HttpClient", "send", DangerCategory.NETWORK, "发送 HTTP 请求");
        add("java/net/DatagramSocket", "<init>", DangerCategory.NETWORK, "UDP 通信");

        // ---- 进程创建 ----
        add("java/lang/Runtime", "exec", DangerCategory.PROCESS, "执行外部命令");
        add("java/lang/ProcessBuilder", "start", DangerCategory.PROCESS, "启动外部进程");

        // ---- 反射 ----
        add("java/lang/Class", "forName", DangerCategory.REFLECTION, "按名称加载类");
        add("java/lang/reflect/Method", "invoke", DangerCategory.REFLECTION, "反射调用方法");
        add("java/lang/reflect/Field", "setAccessible", DangerCategory.REFLECTION, "绕过访问控制");
        add("java/lang/reflect/Method", "setAccessible", DangerCategory.REFLECTION, "绕过访问控制");
        add("java/lang/reflect/AccessibleObject", "setAccessible", DangerCategory.REFLECTION, "绕过访问控制");
        add("java/lang/invoke/MethodHandles", "lookup", DangerCategory.REFLECTION, "MethodHandle 查找");

        // ---- Unsafe / 底层 ----
        add("sun/misc/Unsafe", null, DangerCategory.UNSAFE, "sun.misc.Unsafe 底层操作");
        add("jdk/internal/misc/Unsafe", null, DangerCategory.UNSAFE, "jdk.internal Unsafe 底层操作");

        // ---- 动态类加载/定义(高级规避手段,最高风险)----
        add("java/lang/ClassLoader", "defineClass", DangerCategory.CLASSLOADING, "动态定义类");
        add("sun/misc/Unsafe", "defineClass", DangerCategory.CLASSLOADING, "通过 Unsafe 定义类(隐藏来源)");
        add("sun/misc/Unsafe", "defineAnonymousClass", DangerCategory.CLASSLOADING, "定义匿名类");
        add("java/lang/invoke/MethodHandles$Lookup", "defineClass", DangerCategory.CLASSLOADING, "Lookup 定义类");

        // ---- 本地库(JNI)加载:native 加固/后门核心动作,可完全躲过字节码扫描 ----
        add("java/lang/System", "load", DangerCategory.NATIVE_LOADING, "加载本地库(绝对路径)");
        add("java/lang/System", "loadLibrary", DangerCategory.NATIVE_LOADING, "加载本地库(库名)");
        add("java/lang/Runtime", "load", DangerCategory.NATIVE_LOADING, "加载本地库(绝对路径)");
        add("java/lang/Runtime", "loadLibrary", DangerCategory.NATIVE_LOADING, "加载本地库(库名)");
    }

    private static void add(String owner, String method, DangerCategory cat, String desc) {
        RULES.add(new Rule(owner, method, cat, desc));
    }

    private DangerousCallTable() {
    }

    /**
     * 匹配一次调用,返回命中的规则;未命中返回 null。
     */
    public static Rule match(String owner, String name) {
        for (Rule r : RULES) {
            if (r.matches(owner, name)) {
                return r;
            }
        }
        return null;
    }
}
