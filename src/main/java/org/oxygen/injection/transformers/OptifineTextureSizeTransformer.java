package org.oxygen.injection.transformers;

import net.minecraft.launchwrapper.IClassTransformer;
import org.lwjgl.opengl.GL11;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * OptiFine 1.8.9 replaces the max texture size lookup used by TextureMap with
 * its own net.optifine.util.TextureUtils#getGLMaximumTextureSize(), which probes
 * GL_PROXY_TEXTURE_2D. Zink (and some other GLES wrappers) answer that probe
 * with 0, so it returns -1 and Stitcher is created with (-1, -1), crashing with
 * "Unable to fit: ..., atlasMax: -1x-1".
 *
 * This transformer is registered by MixinLoader and simply replaces the body of
 * that method with a plain glGetInteger(GL_MAX_TEXTURE_SIZE) lookup (falling
 * back to 16384). When OptiFine is not installed the target class is never
 * loaded, so the transformer never matches anything.
 */
public class OptifineTextureSizeTransformer implements IClassTransformer {

    private static final String TARGET = "net.optifine.util.TextureUtils";
    private static final String SELF = "org/oxygen/injection/transformers/OptifineTextureSizeTransformer";

    public OptifineTextureSizeTransformer() {
        System.out.println("[Oxygen] OptifineTextureSizeTransformer registered");
    }

    @Override
    public byte[] transform(String name, String transformedName, byte[] basicClass) {
        if (basicClass == null) return null;
        if (!TARGET.equals(name) && !TARGET.equals(transformedName)) return basicClass;
        try {
            ClassReader cr = new ClassReader(basicClass);
            ClassWriter cw = new ClassWriter(cr, ClassWriter.COMPUTE_MAXS);
            cr.accept(new ClassVisitor(Opcodes.ASM5, cw) {
                @Override
                public MethodVisitor visitMethod(int access, String methodName, String desc, String signature, String[] exceptions) {
                    if ("getGLMaximumTextureSize".equals(methodName) && "()I".equals(desc)) {
                        MethodVisitor mv = super.visitMethod(access, methodName, desc, signature, exceptions);
                        mv.visitCode();
                        mv.visitMethodInsn(Opcodes.INVOKESTATIC, SELF, "maxTextureSize", "()I", false);
                        mv.visitInsn(Opcodes.IRETURN);
                        mv.visitMaxs(1, 0);
                        mv.visitEnd();
                        return null;
                    }
                    return super.visitMethod(access, methodName, desc, signature, exceptions);
                }
            }, ClassReader.SKIP_DEBUG);
            System.out.println("[Oxygen] Patched OptiFine max texture size probe");
            return cw.toByteArray();
        } catch (Throwable t) {
            System.err.println("[Oxygen] Failed to patch OptiFine max texture size: " + t);
            return basicClass;
        }
    }

    /** Safe replacement for the GL_PROXY_TEXTURE_2D probe. */
    public static int maxTextureSize() {
        try {
            int size = GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE);
            if (size > 0) return size;
        } catch (Throwable ignored) {
        }
        return 16384;
    }
}
