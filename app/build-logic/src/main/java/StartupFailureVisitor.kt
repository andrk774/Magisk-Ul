import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.Label
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes

// libsu 6.0.0 clears isInitMain only on a successful return from build().
// A timeout otherwise makes every later Retry fail before it even starts.
// Restore the guard on the exceptional path while still inside synchronized
// get(). Keep the original exception, normal path and recursion guard intact.
// Remove this workaround when upgrading to a version with a finally block.
internal class StartupFailureVisitor(next: ClassVisitor) : ClassVisitor(Opcodes.ASM9, next) {
    companion object {
        const val NAME = "com.topjohnwu.superuser.internal.MainShell"
        private const val INTERNAL = "com/topjohnwu/superuser/internal/"
        private const val RESULT = "()L${INTERNAL}ShellImpl;"
    }

    private var guarded = false
    private var hasFlag = false

    override fun visitField(
        access: Int, name: String, descriptor: String, signature: String?, value: Any?
    ): org.objectweb.asm.FieldVisitor? {
        if (name == "isInitMain" && descriptor == "Z" && access and Opcodes.ACC_STATIC != 0) {
            hasFlag = true
        }
        return super.visitField(access, name, descriptor, signature, value)
    }

    override fun visitMethod(
        access: Int, name: String, descriptor: String, signature: String?,
        exceptions: Array<out String>?
    ): MethodVisitor? {
        val next = super.visitMethod(access, name, descriptor, signature, exceptions)
        if (name != "get" || descriptor != RESULT) return next
        check(access and Opcodes.ACC_SYNCHRONIZED != 0 && access and Opcodes.ACC_STATIC != 0)
        return object : MethodVisitor(Opcodes.ASM9, next) {
            override fun visitMethodInsn(
                opcode: Int, owner: String, name: String, descriptor: String, isInterface: Boolean
            ) {
                if (opcode != Opcodes.INVOKEVIRTUAL || owner != INTERNAL + "BuilderImpl" ||
                    name != "build" || descriptor != RESULT) {
                    super.visitMethodInsn(opcode, owner, name, descriptor, isInterface)
                    return
                }
                check(!guarded && hasFlag)
                guarded = true
                val start = Label()
                val end = Label()
                val failure = Label()
                val success = Label()
                visitTryCatchBlock(start, end, failure, null)
                visitLabel(start)
                super.visitMethodInsn(opcode, owner, name, descriptor, isInterface)
                visitLabel(end)
                visitJumpInsn(Opcodes.GOTO, success)
                visitLabel(failure)
                visitInsn(Opcodes.ICONST_0)
                visitFieldInsn(Opcodes.PUTSTATIC, INTERNAL + "MainShell", "isInitMain", "Z")
                visitInsn(Opcodes.ATHROW)
                visitLabel(success)
            }
        }
    }

    override fun visitEnd() {
        check(guarded) { "Review libsu startup handling after a dependency change" }
        super.visitEnd()
    }
}
