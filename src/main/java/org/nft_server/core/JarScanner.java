package org.nft_server.core;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 遍历 JAR 文件,读取其中所有 .class 条目的原始字节。
 * 只做 IO,不解析字节码——解析交给 {@link ClassAnalyzer}。
 */
public class JarScanner {

    /**
     * 一个 class 条目:JAR 内路径 + 原始字节。
     */
    public static class ClassEntry {
        public final String entryName;
        public final byte[] bytes;

        public ClassEntry(String entryName, byte[] bytes) {
            this.entryName = entryName;
            this.bytes = bytes;
        }
    }

    /**
     * 读取 JAR 内所有 .class。使用流式读取,避免超大 JAR 一次性占用过多内存。
     *
     * @param jarPath JAR 路径
     * @return class 条目列表
     */
    public List<ClassEntry> scan(String jarPath) throws IOException {
        List<ClassEntry> entries = new ArrayList<>();
        try (ZipInputStream zis = new ZipInputStream(
                new java.io.BufferedInputStream(new java.io.FileInputStream(jarPath)))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                String name = entry.getName();
                if (!name.endsWith(".class")) {
                    continue;
                }
                // module-info / package-info 无分析价值,跳过
                if (name.endsWith("module-info.class") || name.endsWith("package-info.class")) {
                    continue;
                }
                byte[] bytes = readAll(zis);
                entries.add(new ClassEntry(name, bytes));
            }
        }
        return entries;
    }

    private byte[] readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream(8192);
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) {
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }
}
