package org.nft_server.agent;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;

/**
 * 网络出口 ASM 插桩转换器。
 *
 * 在目标 JDK 方法入口注入对 {@link NetEventProbe} 的静态回调,捕获域名/地址:
 *  - java/net/InetAddress#getAllByName(String) / getByName(String) → onResolve(host)
 *  - java/net/Socket#connect(SocketAddress, int)                    → onConnect(addr)
 *  - sun/nio/ch/SocketChannelImpl#connect(SocketAddress)            → onConnect(addr)
 *
 * DNS 解析(getAllByName)是"回家"第一步且能拿到<b>域名</b>,是最高价值 hook 点,
 * 无论后门用 Socket、NIO 还是 HttpClient 都会先经过它。connect 补充裸 IP 连接。
 */
public class NetHookTransformer implements ClassFileTransformer {

    static final String PROBE = "org/nft_server/agent/NetEventProbe";

    /** 需要插桩的 JDK 目标类(内部名)。 */
    static final String[] TARGET_INTERNAL = {
            "java/net/InetAddress",
            "java/net/Socket",
            "sun/nio/ch/SocketChannelImpl",
    };

    @Override
    public byte[] transform(ClassLoader loader, String className, Class<?> classBeingRedefined,
                            ProtectionDomain protectionDomain, byte[] classfileBuffer) {
        if (className == null || !isTarget(className)) {
            return null;
        }
        try {
            ClassReader cr = new ClassReader(classfileBuffer);
            // COMPUTE_MAXS 让 ASM 重算栈/局部大小(我们插入了新调用)
            ClassWriter cw = new ClassWriter(cr, ClassWriter.COMPUTE_MAXS);
            cr.accept(new HookClassVisitor(cw, className), 0);
            return cw.toByteArray();
        } catch (Throwable t) {
            NetAgent.log("插桩失败 " + className + ": " + t);
            return null; // 失败则保留原类,不影响运行
        }
    }

    private boolean isTarget(String internalName) {
        for (String t : TARGET_INTERNAL) {
            if (t.equals(internalName)) {
                return true;
            }
        }
        return false;
    }

    public void retransformTargets(Instrumentation inst) {
        for (String internal : TARGET_INTERNAL) {
            String binary = internal.replace('/', '.');
            try {
                Class<?> c = Class.forName(binary, false, null);
                if (inst.isModifiableClass(c)) {
                    inst.retransformClasses(c);
                }
            } catch (Throwable t) {
                NetAgent.log("retransform 跳过 " + binary + ": " + t);
            }
        }
    }

    /** 类级访问器:按类名分发到具体方法插桩。 */
    private static class HookClassVisitor extends ClassVisitor {
        private final String className;

        HookClassVisitor(ClassVisitor cv, String className) {
            super(Opcodes.ASM9, cv);
            this.className = className;
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String descriptor,
                                         String signature, String[] exceptions) {
            MethodVisitor mv = super.visitMethod(access, name, descriptor, signature, exceptions);
            return new HookMethodVisitor(mv, className, name, descriptor);
        }
    }

    /** 方法级访问器:在匹配的方法入口注入探针调用。 */
    private static class HookMethodVisitor extends MethodVisitor {
        private final String className;
        private final String methodName;
        private final String desc;

        HookMethodVisitor(MethodVisitor mv, String className, String methodName, String desc) {
            super(Opcodes.ASM9, mv);
            this.className = className;
            this.methodName = methodName;
            this.desc = desc;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            injectProbe();
        }

        private void injectProbe() {
            // InetAddress.getAllByName(String) / getByName(String):第一个参数是 host
            if (className.equals("java/net/InetAddress")
                    && (methodName.equals("getAllByName") || methodName.equals("getByName"))
                    && desc.startsWith("(Ljava/lang/String;")) {
                // 静态方法,arg0 在 slot 0
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, PROBE, "onResolve",
                        "(Ljava/lang/String;)V", false);
                return;
            }
            // Socket.connect(SocketAddress[, int]) / SocketChannelImpl.connect(SocketAddress)
            if ((className.equals("java/net/Socket") || className.equals("sun/nio/ch/SocketChannelImpl"))
                    && methodName.equals("connect")
                    && desc.startsWith("(Ljava/net/SocketAddress;")) {
                // 实例方法,arg0(SocketAddress)在 slot 1
                mv.visitVarInsn(Opcodes.ALOAD, 1);
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, PROBE, "onConnectAddr",
                        "(Ljava/net/SocketAddress;)V", false);
            }
        }
    }
}
