package miwayomi.extension

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.FieldInsnNode
import org.objectweb.asm.tree.FrameNode
import org.objectweb.asm.tree.IincInsnNode
import org.objectweb.asm.tree.InsnList
import org.objectweb.asm.tree.InsnNode
import org.objectweb.asm.tree.IntInsnNode
import org.objectweb.asm.tree.InvokeDynamicInsnNode
import org.objectweb.asm.tree.JumpInsnNode
import org.objectweb.asm.tree.LabelNode
import org.objectweb.asm.tree.LdcInsnNode
import org.objectweb.asm.tree.LineNumberNode
import org.objectweb.asm.tree.LookupSwitchInsnNode
import org.objectweb.asm.tree.MethodInsnNode
import org.objectweb.asm.tree.MethodNode
import org.objectweb.asm.tree.MultiANewArrayInsnNode
import org.objectweb.asm.tree.TableSwitchInsnNode
import org.objectweb.asm.tree.TypeInsnNode
import org.objectweb.asm.tree.VarInsnNode
import java.io.File
import java.io.FileOutputStream
import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarOutputStream

object JarFixer {

    private const val OLD_FIX_MARKER = "META-INF/miwayomi-jarfixed"
    private const val FIX_MARKER = "META-INF/miwayomi-jarfixed-v6"

    /** True if [jar] was already processed by [fixStackmapFrames]. */
    fun isFixed(jar: File): Boolean = try {
        JarFile(jar).use { jf -> jf.getJarEntry(FIX_MARKER) != null }
    } catch (e: Exception) {
        false
    }

    fun fixStackmapFrames(jar: File) {
        val appLoader = Thread.currentThread().contextClassLoader ?: javaClass.classLoader
        try {
            val classes = LinkedHashMap<String, ClassNode>()
            val originalBytes = HashMap<String, ByteArray>()
            val others = mutableListOf<Pair<String, ByteArray>>()
            val needInit = mutableSetOf<Pair<String, String>>()
            JarFile(jar).use { jf ->
                val e = jf.entries()
                while (e.hasMoreElements()) {
                    val entry = e.nextElement()
                    if (entry.isDirectory) continue
                    val data = jf.getInputStream(entry).readBytes()
                    if (entry.name.endsWith(".class")) {
                        try {
                            val cn = ClassNode()
                            ClassReader(data).accept(cn, 0)
                            classes[entry.name] = cn
                            originalBytes[entry.name] = data
                        } catch (_: Throwable) {
                            others.add(entry.name to data)
                        }
                    } else if (!entry.name.startsWith(OLD_FIX_MARKER)) {
                        others.add(entry.name to data)
                    }
                }
            }

            // Snapshot each class's plain serialization before any fix, so we can
            // tell exactly which classes the fixers changed.
            val plainBefore = HashMap<String, ByteArray?>()
            classes.forEach { (name, cn) ->
                try {
                    plainBefore[name] = ClassWriter(0).apply { cn.accept(this) }.toByteArray()
                } catch (_: Throwable) {
                    plainBefore[name] = null
                }
            }

            classes.values.forEach { cn ->
                // Only fix the `invokespecial <init>` owner of `new T; dup; ...;
                // invokespecial <init>` constructions. This is the corruption dex2jar
                // introduces, and it is the only rewrite that is safe for every jar:
                // a clean jar has no such mismatch (the JVM verifier requires the
                // <init> owner to be the constructed type), so it is left untouched.
                // The other fixers (constructor super-call, phantom `new`, field-new
                // inference) proved too aggressive: they rewrite valid bytecode in
                // some extensions and break them with VerifyError.
                fixWrongInitOwner(cn, needInit, classes, appLoader)
                fixPhantomObjectConsumer(cn, needInit, classes)
            }

            var changed = true
            while (changed) {
                changed = false
                needInit.toList().forEach { (internal, desc) ->
                    val cn = classes[internal + ".class"] ?: return@forEach
                    if (cn.access and Opcodes.ACC_INTERFACE != 0) return@forEach
                    val has = cn.methods.any { it.name == "<init>" && it.desc == desc }
                    if (!has) {
                        val m = MethodNode(Opcodes.ACC_PUBLIC, "<init>", desc, null, null)
                        m.instructions.add(VarInsnNode(Opcodes.ALOAD, 0))
                        var slot = 1
                        for (t in Type.getArgumentTypes(desc)) {
                            when (t.sort) {
                                Type.LONG -> { m.instructions.add(VarInsnNode(Opcodes.LLOAD, slot)); slot += 2 }
                                Type.DOUBLE -> { m.instructions.add(VarInsnNode(Opcodes.DLOAD, slot)); slot += 2 }
                                Type.FLOAT -> { m.instructions.add(VarInsnNode(Opcodes.FLOAD, slot)); slot++ }
                                Type.INT, Type.SHORT, Type.BYTE, Type.CHAR, Type.BOOLEAN -> { m.instructions.add(VarInsnNode(Opcodes.ILOAD, slot)); slot++ }
                                else -> { m.instructions.add(VarInsnNode(Opcodes.ALOAD, slot)); slot++ }
                            }
                        }
                        m.instructions.add(MethodInsnNode(Opcodes.INVOKESPECIAL, cn.superName, "<init>", desc, false))
                        m.instructions.add(InsnNode(Opcodes.RETURN))
                        cn.methods.add(m)
                        if (classes.containsKey(cn.superName + ".class")) {
                            needInit.add(cn.superName to desc)
                        }
                        changed = true
                    }
                }
            }

            // Only classes the fixers changed, or classes missing required
            // StackMapTable frames (e.g. dex2jar Java 7+ output), need frame
            // recomputation. Keep untouched valid classes as original bytes.
            val dirty = HashSet<String>()
            val needFrames = HashSet<String>()
            classes.forEach { (name, cn) ->
                val before = plainBefore[name]
                if (before != null) {
                    val after = try {
                        ClassWriter(0).apply { cn.accept(this) }.toByteArray()
                    } catch (_: Throwable) {
                        null
                    }
                    if (after == null || !before.contentEquals(after)) {
                        dirty.add(name)
                        needFrames.add(name)
                    }
                }
                if (hasMissingStackMapFrames(cn)) {
                    needFrames.add(name)
                }
            }

            val tmp = File(jar.parentFile, jar.name + ".tmp")
            try {
                JarOutputStream(FileOutputStream(tmp)).use { jos ->
                    // Mark the jar as fixed so this only runs once per extension.
                    jos.putNextEntry(JarEntry(FIX_MARKER))
                    jos.write("fixed\n".toByteArray())
                    jos.closeEntry()
                    classes.forEach { (name, cn) ->
                        val bytes = if (!needFrames.contains(name)) {
                            // Unchanged valid class: keep the original bytes untouched.
                            originalBytes[name]
                        } else {
                            writeWithFrames(cn, classes, appLoader, originalBytes[name])
                        }
                        if (bytes != null) {
                            jos.putNextEntry(JarEntry(name))
                            jos.write(bytes)
                            jos.closeEntry()
                        }
                    }
                    others.forEach { (name, data) ->
                        jos.putNextEntry(JarEntry(name))
                        jos.write(data)
                        jos.closeEntry()
                    }
                }
                // Replace the original jar only after the fixed copy was written
                // successfully, so a failure never corrupts the extension jar.
                try {
                    java.nio.file.Files.move(
                        tmp.toPath(), jar.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    )
                } catch (_: Exception) {
                    java.nio.file.Files.move(
                        tmp.toPath(), jar.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    )
                }
            } catch (e: Exception) {
                tmp.delete()
                throw e
            }
        } catch (e: Exception) {
            System.err.println("fixStackmapFrames error in $jar: $e")
        }
    }

    private sealed interface SlotVal {
        data class Uninit(val newInsn: TypeInsnNode) : SlotVal
        data object UninitThis : SlotVal
        data object Val1 : SlotVal
        data object Val2 : SlotVal
        data object Top : SlotVal
    }

    private data class SimFrame(
        val locals: MutableList<SlotVal>,
        val stack: MutableList<SlotVal>,
    ) {
        fun copy(): SimFrame = SimFrame(locals.toMutableList(), stack.toMutableList())

        fun mergeFrom(other: SimFrame): Boolean {
            var changed = false
            val maxL = maxOf(locals.size, other.locals.size)
            while (locals.size < maxL) {
                locals.add(SlotVal.Top)
                changed = true
            }
            for (i in 0 until other.locals.size) {
                val merged = mergeSlot(locals[i], other.locals[i])
                if (merged != locals[i]) {
                    locals[i] = merged
                    changed = true
                }
            }
            if (stack.size == other.stack.size) {
                for (i in stack.indices) {
                    val merged = mergeSlot(stack[i], other.stack[i])
                    if (merged != stack[i]) {
                        stack[i] = merged
                        changed = true
                    }
                }
            }
            return changed
        }

        private fun mergeSlot(a: SlotVal, b: SlotVal): SlotVal = when {
            a == b -> a
            a is SlotVal.Uninit || b is SlotVal.Uninit -> SlotVal.Top
            a == SlotVal.Top || b == SlotVal.Top -> SlotVal.Top
            a == SlotVal.Val2 || b == SlotVal.Val2 -> SlotVal.Top
            else -> SlotVal.Val1
        }
    }

    private fun hasConstructor(
        owner: String,
        desc: String,
        classes: Map<String, ClassNode>,
        appLoader: ClassLoader,
    ): Boolean {
        classes["$owner.class"]?.let { cn ->
            return cn.methods.any { it.name == "<init>" && it.desc == desc }
        }
        return runCatching {
            val clazz = Class.forName(owner.replace('/', '.'), false, appLoader)
            clazz.declaredConstructors.any { Type.getConstructorDescriptor(it) == desc }
        }.getOrDefault(false)
    }

    private fun fixWrongInitOwner(
        cn: ClassNode,
        needInit: MutableSet<Pair<String, String>>,
        classes: Map<String, ClassNode>,
        appLoader: ClassLoader,
    ) {
        val isEnum = cn.superName == "java/lang/Enum" || (cn.access and Opcodes.ACC_ENUM) != 0
        cn.methods.forEach { m ->
            val insns = m.instructions ?: return@forEach
            val nInsns = insns.size()
            if (nInsns == 0) return@forEach

            val labelToIdx = HashMap<LabelNode, Int>()
            for (idx in 0 until nInsns) {
                val node = insns[idx]
                if (node is LabelNode) labelToIdx[node] = idx
            }

            // Build initial entry frame
            val initLocals = mutableListOf<SlotVal>()
            if ((m.access and Opcodes.ACC_STATIC) == 0) {
                initLocals.add(if (m.name == "<init>") SlotVal.UninitThis else SlotVal.Val1)
            }
            for (t in Type.getArgumentTypes(m.desc)) {
                if (t.size == 2) {
                    initLocals.add(SlotVal.Val2)
                    initLocals.add(SlotVal.Top)
                } else {
                    initLocals.add(SlotVal.Val1)
                }
            }

            val frames = arrayOfNulls<SimFrame>(nInsns)
            val work = java.util.ArrayDeque<Int>()
            frames[0] = SimFrame(initLocals, mutableListOf())
            work.add(0)

            val matchedInits = LinkedHashMap<MethodInsnNode, TypeInsnNode>()

            fun enqueue(targetIdx: Int, frame: SimFrame) {
                if (targetIdx !in 0 until nInsns) return
                val existing = frames[targetIdx]
                if (existing == null) {
                    frames[targetIdx] = frame
                    work.add(targetIdx)
                } else if (existing.mergeFrom(frame)) {
                    work.add(targetIdx)
                }
            }

            fun pop1(stack: MutableList<SlotVal>): SlotVal =
                if (stack.isNotEmpty()) stack.removeAt(stack.size - 1) else SlotVal.Val1

            fun popN(stack: MutableList<SlotVal>, n: Int) {
                repeat(n) { pop1(stack) }
            }

            fun pushType(stack: MutableList<SlotVal>, t: Type) {
                when (t.size) {
                    2 -> {
                        stack.add(SlotVal.Val2)
                        stack.add(SlotVal.Top)
                    }
                    1 -> stack.add(SlotVal.Val1)
                }
            }

            fun setLocal(locals: MutableList<SlotVal>, idx: Int, v: SlotVal) {
                while (locals.size <= idx) locals.add(SlotVal.Top)
                locals[idx] = v
            }

            var steps = 0
            val maxSteps = nInsns * 32 + 1024
            while (work.isNotEmpty() && steps < maxSteps) {
                steps++
                val idx = work.removeFirst()
                val cur = frames[idx]?.copy() ?: continue
                val insn = insns[idx]
                val st = cur.stack
                val loc = cur.locals
                var fallthrough = true
                val targets = mutableListOf<Int>()

                when (insn) {
                    is LabelNode, is LineNumberNode, is FrameNode, is IincInsnNode -> {}
                    is InsnNode -> when (insn.opcode) {
                        Opcodes.NOP -> {}
                        Opcodes.ACONST_NULL,
                        Opcodes.ICONST_M1, Opcodes.ICONST_0, Opcodes.ICONST_1, Opcodes.ICONST_2,
                        Opcodes.ICONST_3, Opcodes.ICONST_4, Opcodes.ICONST_5,
                        Opcodes.FCONST_0, Opcodes.FCONST_1, Opcodes.FCONST_2,
                        -> st.add(SlotVal.Val1)
                        Opcodes.LCONST_0, Opcodes.LCONST_1, Opcodes.DCONST_0, Opcodes.DCONST_1 -> {
                            st.add(SlotVal.Val2); st.add(SlotVal.Top)
                        }
                        Opcodes.IALOAD, Opcodes.FALOAD, Opcodes.AALOAD,
                        Opcodes.BALOAD, Opcodes.CALOAD, Opcodes.SALOAD,
                        -> { popN(st, 2); st.add(SlotVal.Val1) }
                        Opcodes.LALOAD, Opcodes.DALOAD -> {
                            popN(st, 2); st.add(SlotVal.Val2); st.add(SlotVal.Top)
                        }
                        Opcodes.IASTORE, Opcodes.FASTORE, Opcodes.AASTORE,
                        Opcodes.BASTORE, Opcodes.CASTORE, Opcodes.SASTORE,
                        -> popN(st, 3)
                        Opcodes.LASTORE, Opcodes.DASTORE -> popN(st, 4)
                        Opcodes.POP -> pop1(st)
                        Opcodes.POP2 -> popN(st, 2)
                        Opcodes.DUP -> { val v = pop1(st); st.add(v); st.add(v) }
                        Opcodes.DUP_X1 -> {
                            val v1 = pop1(st); val v2 = pop1(st)
                            st.add(v1); st.add(v2); st.add(v1)
                        }
                        Opcodes.DUP_X2 -> {
                            val v1 = pop1(st); val v2 = pop1(st); val v3 = pop1(st)
                            st.add(v1); st.add(v3); st.add(v2); st.add(v1)
                        }
                        Opcodes.DUP2 -> {
                            val v1 = pop1(st); val v2 = pop1(st)
                            st.add(v2); st.add(v1); st.add(v2); st.add(v1)
                        }
                        Opcodes.DUP2_X1 -> {
                            val v1 = pop1(st); val v2 = pop1(st); val v3 = pop1(st)
                            st.add(v2); st.add(v1); st.add(v3); st.add(v2); st.add(v1)
                        }
                        Opcodes.DUP2_X2 -> {
                            val v1 = pop1(st); val v2 = pop1(st); val v3 = pop1(st); val v4 = pop1(st)
                            st.add(v2); st.add(v1); st.add(v4); st.add(v3); st.add(v2); st.add(v1)
                        }
                        Opcodes.SWAP -> {
                            val v1 = pop1(st); val v2 = pop1(st)
                            st.add(v1); st.add(v2)
                        }
                        Opcodes.IADD, Opcodes.FADD, Opcodes.ISUB, Opcodes.FSUB,
                        Opcodes.IMUL, Opcodes.FMUL, Opcodes.IDIV, Opcodes.FDIV,
                        Opcodes.IREM, Opcodes.FREM, Opcodes.ISHL, Opcodes.ISHR,
                        Opcodes.IUSHR, Opcodes.IAND, Opcodes.IOR, Opcodes.IXOR,
                        Opcodes.FCMPL, Opcodes.FCMPG,
                        -> { popN(st, 2); st.add(SlotVal.Val1) }
                        Opcodes.LADD, Opcodes.DADD, Opcodes.LSUB, Opcodes.DSUB,
                        Opcodes.LMUL, Opcodes.DMUL, Opcodes.LDIV, Opcodes.DDIV,
                        Opcodes.LREM, Opcodes.DREM, Opcodes.LAND, Opcodes.LOR, Opcodes.LXOR,
                        -> { popN(st, 4); st.add(SlotVal.Val2); st.add(SlotVal.Top) }
                        Opcodes.LSHL, Opcodes.LSHR, Opcodes.LUSHR -> {
                            popN(st, 3); st.add(SlotVal.Val2); st.add(SlotVal.Top)
                        }
                        Opcodes.INEG, Opcodes.FNEG,
                        Opcodes.I2F, Opcodes.F2I, Opcodes.I2B, Opcodes.I2C, Opcodes.I2S,
                        Opcodes.ARRAYLENGTH,
                        -> { pop1(st); st.add(SlotVal.Val1) }
                        Opcodes.LNEG, Opcodes.DNEG, Opcodes.L2D, Opcodes.D2L -> {
                            popN(st, 2); st.add(SlotVal.Val2); st.add(SlotVal.Top)
                        }
                        Opcodes.I2L, Opcodes.I2D, Opcodes.F2L, Opcodes.F2D -> {
                            pop1(st); st.add(SlotVal.Val2); st.add(SlotVal.Top)
                        }
                        Opcodes.L2I, Opcodes.L2F, Opcodes.D2I, Opcodes.D2F -> {
                            popN(st, 2); st.add(SlotVal.Val1)
                        }
                        Opcodes.LCMP, Opcodes.DCMPL, Opcodes.DCMPG -> {
                            popN(st, 4); st.add(SlotVal.Val1)
                        }
                        Opcodes.IRETURN, Opcodes.FRETURN, Opcodes.ARETURN, Opcodes.ATHROW -> {
                            pop1(st); fallthrough = false
                        }
                        Opcodes.LRETURN, Opcodes.DRETURN -> {
                            popN(st, 2); fallthrough = false
                        }
                        Opcodes.RETURN -> fallthrough = false
                        Opcodes.MONITORENTER, Opcodes.MONITOREXIT -> pop1(st)
                    }
                    is IntInsnNode -> when (insn.opcode) {
                        Opcodes.BIPUSH, Opcodes.SIPUSH -> st.add(SlotVal.Val1)
                        Opcodes.NEWARRAY -> { pop1(st); st.add(SlotVal.Val1) }
                    }
                    is LdcInsnNode -> {
                        if (insn.cst is Long || insn.cst is Double) {
                            st.add(SlotVal.Val2); st.add(SlotVal.Top)
                        } else {
                            st.add(SlotVal.Val1)
                        }
                    }
                    is VarInsnNode -> when (insn.opcode) {
                        Opcodes.ILOAD, Opcodes.FLOAD -> st.add(SlotVal.Val1)
                        Opcodes.ALOAD -> st.add(loc.getOrElse(insn.`var`) { SlotVal.Val1 })
                        Opcodes.LLOAD, Opcodes.DLOAD -> { st.add(SlotVal.Val2); st.add(SlotVal.Top) }
                        Opcodes.ISTORE, Opcodes.FSTORE -> { pop1(st); setLocal(loc, insn.`var`, SlotVal.Val1) }
                        Opcodes.ASTORE -> setLocal(loc, insn.`var`, pop1(st))
                        Opcodes.LSTORE, Opcodes.DSTORE -> {
                            popN(st, 2)
                            setLocal(loc, insn.`var`, SlotVal.Val2)
                            setLocal(loc, insn.`var` + 1, SlotVal.Top)
                        }
                        Opcodes.RET -> fallthrough = false
                    }
                    is TypeInsnNode -> when (insn.opcode) {
                        Opcodes.NEW -> st.add(SlotVal.Uninit(insn))
                        Opcodes.ANEWARRAY, Opcodes.CHECKCAST, Opcodes.INSTANCEOF -> {
                            pop1(st); st.add(SlotVal.Val1)
                        }
                    }
                    is FieldInsnNode -> {
                        val ft = Type.getType(insn.desc)
                        when (insn.opcode) {
                            Opcodes.GETSTATIC -> pushType(st, ft)
                            Opcodes.PUTSTATIC -> popN(st, ft.size)
                            Opcodes.GETFIELD -> { pop1(st); pushType(st, ft) }
                            Opcodes.PUTFIELD -> { popN(st, ft.size); pop1(st) }
                        }
                    }
                    is MethodInsnNode -> {
                        val argSlots = Type.getArgumentTypes(insn.desc).sumOf { it.size }
                        popN(st, argSlots)
                        if (insn.opcode != Opcodes.INVOKESTATIC) {
                            val recv = pop1(st)
                            if (insn.opcode == Opcodes.INVOKESPECIAL && insn.name == "<init>") {
                                if (recv is SlotVal.Uninit) {
                                    matchedInits[insn] = recv.newInsn
                                    for (s in st.indices) if (st[s] == recv) st[s] = SlotVal.Val1
                                    for (l in loc.indices) if (loc[l] == recv) loc[l] = SlotVal.Val1
                                } else if (recv == SlotVal.UninitThis) {
                                    for (s in st.indices) if (st[s] == SlotVal.UninitThis) st[s] = SlotVal.Val1
                                    for (l in loc.indices) if (loc[l] == SlotVal.UninitThis) loc[l] = SlotVal.Val1
                                }
                            }
                        }
                        pushType(st, Type.getReturnType(insn.desc))
                    }
                    is InvokeDynamicInsnNode -> {
                        val argSlots = Type.getArgumentTypes(insn.desc).sumOf { it.size }
                        popN(st, argSlots)
                        pushType(st, Type.getReturnType(insn.desc))
                    }
                    is MultiANewArrayInsnNode -> {
                        popN(st, insn.dims); st.add(SlotVal.Val1)
                    }
                    is JumpInsnNode -> {
                        when (insn.opcode) {
                            Opcodes.IFEQ, Opcodes.IFNE, Opcodes.IFLT, Opcodes.IFGE,
                            Opcodes.IFGT, Opcodes.IFLE, Opcodes.IFNULL, Opcodes.IFNONNULL,
                            -> pop1(st)
                            Opcodes.IF_ICMPEQ, Opcodes.IF_ICMPNE, Opcodes.IF_ICMPLT,
                            Opcodes.IF_ICMPGE, Opcodes.IF_ICMPGT, Opcodes.IF_ICMPLE,
                            Opcodes.IF_ACMPEQ, Opcodes.IF_ACMPNE,
                            -> popN(st, 2)
                            Opcodes.GOTO -> fallthrough = false
                            Opcodes.JSR -> st.add(SlotVal.Val1)
                        }
                        labelToIdx[insn.label]?.let { targets.add(it) }
                    }
                    is TableSwitchInsnNode -> {
                        pop1(st); fallthrough = false
                        labelToIdx[insn.dflt]?.let { targets.add(it) }
                        insn.labels?.forEach { labelToIdx[it]?.let { targets.add(it) } }
                    }
                    is LookupSwitchInsnNode -> {
                        pop1(st); fallthrough = false
                        labelToIdx[insn.dflt]?.let { targets.add(it) }
                        insn.labels?.forEach { labelToIdx[it]?.let { targets.add(it) } }
                    }
                }

                if (fallthrough && idx + 1 < nInsns) {
                    enqueue(idx + 1, if (targets.isEmpty()) cur else cur.copy())
                }
                for (tIdx in targets) {
                    enqueue(tIdx, cur.copy())
                }
                // Propagate into exception handlers covering idx
                m.tryCatchBlocks?.forEach { tcb ->
                    val sIdx = labelToIdx[tcb.start] ?: return@forEach
                    val eIdx = labelToIdx[tcb.end] ?: return@forEach
                    val hIdx = labelToIdx[tcb.handler] ?: return@forEach
                    if (idx in sIdx until eIdx) {
                        val hFrame = SimFrame(loc.toMutableList(), mutableListOf(SlotVal.Val1))
                        enqueue(hIdx, hFrame)
                    }
                }
            }

            // Apply repairs to every matched (NEW -> <init>) pair
            for ((initInsn, newInsn) in matchedInits) {
                val t = newInsn.desc
                val o = initInsn.owner
                if (isEnum && m.name == "<clinit>" && t == "java/lang/Enum" && o == "java/lang/Enum") {
                    newInsn.desc = cn.name
                    initInsn.owner = cn.name
                    needInit.add(cn.name to initInsn.desc)
                    continue
                }
                if (o == t) {
                    if (!classes.containsKey("$t.class") && isAbstractExternalClass(t, appLoader)) {
                        val target = inferConcreteSubclassConsumer(insns, initInsn, t, classes, appLoader)
                        if (target != null) {
                            newInsn.desc = target
                            initInsn.owner = target
                            needInit.add(target to initInsn.desc)
                        }
                    }
                    continue
                }
                if (t == "java/lang/Object" || t == "java/lang/Enum") {
                    newInsn.desc = o
                    needInit.add(o to initInsn.desc)
                } else {
                    val ownerHas = hasConstructor(o, initInsn.desc, classes, appLoader)
                    val newHas = hasConstructor(t, initInsn.desc, classes, appLoader)
                    if (classes.containsKey("$o.class") && ownerHas && !newHas) {
                        // dex2jar corrupted `new` (e.g. ArrayList) while `<init>` points at the real in-jar class.
                        newInsn.desc = o
                        needInit.add(o to initInsn.desc)
                    } else {
                        initInsn.owner = t
                        needInit.add(t to initInsn.desc)
                    }
                }
            }
        }
    }

    private fun isAbstractExternalClass(internalName: String, appLoader: ClassLoader): Boolean =
        runCatching {
            val clazz = Class.forName(internalName.replace('/', '.'), false, appLoader)
            java.lang.reflect.Modifier.isAbstract(clazz.modifiers) && !clazz.isInterface
        }.getOrDefault(false)

    private fun isConcreteSubclassOf(
        candidate: String?,
        abstractSuper: String,
        classes: Map<String, ClassNode>,
        appLoader: ClassLoader,
    ): Boolean {
        if (candidate == null) return false
        val targetCn = classes["$candidate.class"] ?: return false
        if ((targetCn.access and (Opcodes.ACC_INTERFACE or Opcodes.ACC_ABSTRACT)) != 0) return false
        var cur: String? = candidate
        var depth = 0
        while (cur != null && depth < 32) {
            if (cur == abstractSuper) return true
            val node = classes["$cur.class"]
            if (node != null) {
                cur = node.superName
            } else {
                return runCatching {
                    val sup = Class.forName(abstractSuper.replace('/', '.'), false, appLoader)
                    val sub = Class.forName(cur!!.replace('/', '.'), false, appLoader)
                    sup.isAssignableFrom(sub)
                }.getOrDefault(false)
            }
            depth++
        }
        return false
    }

    private fun inferConcreteSubclassConsumer(
        insns: InsnList,
        initInsn: MethodInsnNode,
        abstractType: String,
        classes: Map<String, ClassNode>,
        appLoader: ClassLoader,
    ): String? {
        val initIdx = insns.indexOf(initInsn)
        if (initIdx < 0) return null
        var k = initIdx + 1
        while (k < insns.size() && (insns[k] is LabelNode || insns[k] is LineNumberNode)) k++
        if (k >= insns.size()) return null
        val use = insns[k]
        val direct: String? = when (use) {
            is FieldInsnNode -> if (use.opcode == Opcodes.PUTFIELD || use.opcode == Opcodes.PUTSTATIC) objTypeOf(use.desc) else null
            is TypeInsnNode -> if (use.opcode == Opcodes.CHECKCAST) use.desc else null
            is MethodInsnNode -> Type.getArgumentTypes(use.desc).lastOrNull()?.let { objTypeOf(it.descriptor) }
            else -> null
        }
        if (isConcreteSubclassOf(direct, abstractType, classes, appLoader)) return direct

        if (use is VarInsnNode && use.opcode == Opcodes.ASTORE) {
            val slot = use.`var`
            var j = k + 1
            while (j < insns.size()) {
                val n = insns[j]
                if (n is VarInsnNode && n.opcode == Opcodes.ASTORE && n.`var` == slot) break
                if (n is VarInsnNode && n.opcode == Opcodes.ALOAD && n.`var` == slot) {
                    var m = j + 1
                    while (m < insns.size() && (insns[m] is LabelNode || insns[m] is LineNumberNode)) m++
                    if (m < insns.size()) {
                        val u = insns[m]
                        val cand: String? = when (u) {
                            is FieldInsnNode -> when (u.opcode) {
                                Opcodes.GETFIELD -> u.owner
                                Opcodes.PUTFIELD, Opcodes.PUTSTATIC -> objTypeOf(u.desc)
                                else -> null
                            }
                            is TypeInsnNode -> if (u.opcode == Opcodes.CHECKCAST) u.desc else null
                            is MethodInsnNode -> {
                                if (u.opcode != Opcodes.INVOKESTATIC && Type.getArgumentTypes(u.desc).isEmpty()) u.owner
                                else Type.getArgumentTypes(u.desc).lastOrNull()?.let { objTypeOf(it.descriptor) }
                            }
                            else -> null
                        }
                        if (isConcreteSubclassOf(cand, abstractType, classes, appLoader)) return cand
                    }
                }
                j++
            }
        }
        return null
    }

    /**
     * Repairs `new java/lang/Object; dup; invokespecial java/lang/Object.<init>()V`
     * when immediately consumed as a concrete in-jar class (e.g., argument to a
     * constructor/method call or stored into a typed field).
     */
    private fun fixPhantomObjectConsumer(
        cn: ClassNode,
        needInit: MutableSet<Pair<String, String>>,
        classes: Map<String, ClassNode>,
    ) {
        cn.methods.forEach { m ->
            val insns = m.instructions ?: return@forEach
            var i = 0
            while (i < insns.size()) {
                val n = insns[i]
                if (n is TypeInsnNode && n.opcode == Opcodes.NEW && n.desc == "java/lang/Object") {
                    var k = i + 1
                    while (k < insns.size() && (insns[k] is LabelNode || insns[k] is LineNumberNode)) k++
                    val dup = if (k < insns.size()) insns[k] else null
                    var k2 = k + 1
                    while (k2 < insns.size() && (insns[k2] is LabelNode || insns[k2] is LineNumberNode)) k2++
                    val init = if (k2 < insns.size()) insns[k2] else null
                    if (dup is InsnNode && dup.opcode == Opcodes.DUP &&
                        init is MethodInsnNode && init.opcode == Opcodes.INVOKESPECIAL &&
                        init.owner == "java/lang/Object" && init.name == "<init>" && init.desc == "()V"
                    ) {
                        var k3 = k2 + 1
                        while (k3 < insns.size() && (insns[k3] is LabelNode || insns[k3] is LineNumberNode)) k3++
                        val use = if (k3 < insns.size()) insns[k3] else null
                        val target = when (use) {
                            is FieldInsnNode -> if (use.opcode == Opcodes.PUTFIELD || use.opcode == Opcodes.PUTSTATIC) objTypeOf(use.desc) else null
                            is MethodInsnNode -> Type.getArgumentTypes(use.desc).lastOrNull()?.let { objTypeOf(it.descriptor) }
                            is VarInsnNode -> if (use.opcode == Opcodes.ASTORE) findDirectStoredTarget(insns, use.`var`, k3 + 1) else null
                            else -> null
                        }
                        if (target != null && target != "java/lang/Object") {
                            val targetCn = classes["$target.class"]
                            if (targetCn != null && (targetCn.access and Opcodes.ACC_INTERFACE) == 0) {
                                n.desc = target
                                init.owner = target
                                needInit.add(target to init.desc)
                                i = k3
                                continue
                            }
                        }
                    }
                }
                i++
            }
        }
    }

    private fun fixConstructorSuperCall(cn: ClassNode, needInit: MutableSet<Pair<String, String>>) {
        val superName = cn.superName
        cn.methods.filter { it.name == "<init>" }.forEach { m ->
            val insns = m.instructions
            // Track `new T; dup` constructions so we don't mistake a constructor
            // call on a freshly allocated object for the `this(...)`/`super(...)` call.
            val pending = java.util.ArrayDeque<TypeInsnNode>()
            var pendingDup: TypeInsnNode? = null
            var i = 0
            while (i < insns.size()) {
                val n = insns[i]
                when {
                    n is TypeInsnNode && n.opcode == Opcodes.NEW -> pendingDup = n
                    n is InsnNode && n.opcode == Opcodes.DUP && pendingDup != null -> {
                        pending.push(pendingDup)
                        pendingDup = null
                    }
                    n is MethodInsnNode && n.opcode == Opcodes.INVOKESPECIAL && n.name == "<init>" -> {
                        if (pending.isEmpty()) {
                            // Real `this(...)`/`super(...)` call: must point at this class
                            // or its superclass.
                            if (n.owner != cn.name && n.owner != superName) {
                                n.owner = superName
                                needInit.add(superName to n.desc)
                            }
                            break
                        }
                        pending.pop()
                    }
                }
                i++
            }
        }
    }

    private fun fixPhantomNew(cn: ClassNode, needInit: MutableSet<Pair<String, String>>) {
        cn.methods.forEach { m ->
            val insns = m.instructions
            var i = 0
            while (i < insns.size()) {
                val insn = insns[i]
                if (insn is TypeInsnNode && insn.opcode == Opcodes.NEW && insn.desc == "java/lang/Object") {
                    val dup = if (i + 1 < insns.size()) insns[i + 1] else null
                    val init = if (i + 2 < insns.size()) insns[i + 2] else null
                    if (dup is InsnNode && dup.opcode == Opcodes.DUP &&
                        init is MethodInsnNode && init.name == "<init>"
                    ) {
                        val use = if (i + 3 < insns.size()) insns[i + 3] else null
                        val target = when {
                            use is FieldInsnNode && (use.opcode == Opcodes.PUTFIELD || use.opcode == Opcodes.PUTSTATIC) ->
                                objTypeOf(use.desc)
                            use is VarInsnNode && use.opcode == Opcodes.ASTORE ->
                                findStoreType(insns, use.`var`, i + 4)
                            else -> null
                        }
                        if (target != null && target != "java/lang/Object") {
                            insn.desc = target
                            init.owner = target
                            needInit.add(target to init.desc)
                            i += 3
                        }
                    }
                }
                i++
            }
        }
    }

    private fun fixWrongFieldNew(cn: ClassNode, needInit: MutableSet<Pair<String, String>>, classes: Map<String, ClassNode>) {
        cn.methods.forEach { m ->
            val insns = m.instructions
            var i = 0
            while (i < insns.size()) {
                val n = insns[i]
                if (n is TypeInsnNode && n.opcode == Opcodes.NEW && n.desc != "java/lang/Object") {
                    var k = i + 1
                    while (k < insns.size() && insns[k] !is InsnNode) k++
                    if (k >= insns.size()) { i++; continue }
                    val dup = insns[k]
                    if (dup is InsnNode && dup.opcode == Opcodes.DUP) {
                        // locate the <init> of the constructor (skipping the arguments)
                        var j = k + 1
                        var init: MethodInsnNode? = null
                        var stop = false
                        while (j < insns.size() && !stop) {
                            val u = insns[j]
                            when (u) {
                                is MethodInsnNode -> if (u.opcode == Opcodes.INVOKESPECIAL && u.name == "<init>") { init = u; stop = true } else stop = true
                                is TypeInsnNode -> if (u.opcode == Opcodes.NEW) stop = true
                                is FieldInsnNode -> stop = true
                                else -> {}
                            }
                            if (!stop) j++
                        }
                        if (init != null) {
                            var target: String? = null
                            var consumed = j + 1
                            if (init.owner != n.desc) {
                                // new/init mismatch: the real type is the one defined inside the jar
                                target = realTypeOf(classes, n.desc, init.owner)
                            }
                            if (target == null || target == n.desc) {
                                // scan the consumer of the created object
                                var c = j + 1
                                while (c < insns.size()) {
                                    val u = insns[c]
                                    if (u is FieldInsnNode && (u.opcode == Opcodes.PUTFIELD || u.opcode == Opcodes.PUTSTATIC)) { target = objTypeOf(u.desc); consumed = c + 1; break }
                                    if (u is TypeInsnNode && u.opcode == Opcodes.CHECKCAST) { target = u.desc; consumed = c + 1; break }
                                    if (u is VarInsnNode && u.opcode == Opcodes.ASTORE) { target = findStoreType(insns, u.`var`, c + 1); consumed = c + 1; break }
                                    if (u is MethodInsnNode) break
                                    if (u is InsnNode && u.opcode == Opcodes.POP) break
                                    c++
                                }
                            }
                            if (target != null && target != n.desc) {
                                val targetInJar = classes.containsKey(target + ".class")
                                val newInJar = classes.containsKey(n.desc + ".class")
                                val assignable = isSubclassOf(classes, n.desc, target)
                                // Only rewrite `new` of classes defined INSIDE the jar:
                                // dex2jar mangles the names of in-jar classes. Never rewrite
                                // `new` of an external class (ArrayList, Pair, String, ...) —
                                // those are valid constructions, and rewriting them (e.g. to
                                // a Filter subclass) breaks the extension with VerifyError or
                                // InstantiationError. The `new`-vs-<init> owner mismatch is
                                // handled by fixWrongInitOwner instead.
                                val fix = !assignable && (
                                    targetInJar ||
                                    isSubclassOf(classes, target, n.desc)
                                ) && newInJar
                                if (fix) {
                                    n.desc = target
                                    init.owner = target
                                    needInit.add(target to init.desc)
                                    i = consumed
                                }
                            }
                        }
                    }
                }
                i++
            }
        }
    }

    private fun realTypeOf(classes: Map<String, ClassNode>, a: String, b: String): String? {
        val aIn = classes.containsKey(a + ".class")
        val bIn = classes.containsKey(b + ".class")
        return when {
            aIn && !bIn -> a
            bIn && !aIn -> b
            isSubclassOf(classes, b, a) -> b
            isSubclassOf(classes, a, b) -> a
            else -> null
        }
    }

    private fun isSubclassOf(classes: Map<String, ClassNode>, sub: String, sup: String): Boolean {
        if (sub == sup) return true
        var cur: String? = sub
        var depth = 0
        while (cur != null && depth < 64) {
            if (cur == sup) return true
            val node = classes[cur + ".class"] ?: return false
            if (node.interfaces.contains(sup)) return true
            cur = node.superName
            depth++
        }
        return false
    }

    private fun hasMissingStackMapFrames(cn: ClassNode): Boolean {
        if ((cn.version and 0xFFFF) < Opcodes.V1_7) return false
        for (m in cn.methods) {
            val insns = m.instructions ?: continue
            if (insns.size() == 0) continue
            val targets = HashSet<LabelNode>()
            for (i in 0 until insns.size()) {
                when (val n = insns[i]) {
                    is JumpInsnNode -> targets.add(n.label)
                    is TableSwitchInsnNode -> {
                        targets.add(n.dflt)
                        targets.addAll(n.labels)
                    }
                    is LookupSwitchInsnNode -> {
                        targets.add(n.dflt)
                        targets.addAll(n.labels)
                    }
                }
            }
            m.tryCatchBlocks?.forEach { tcb -> targets.add(tcb.handler) }
            if (targets.isEmpty()) continue

            for (i in 0 until insns.size()) {
                val n = insns[i]
                if (n is LabelNode && targets.contains(n)) {
                    var k = i + 1
                    var foundFrame = false
                    while (k < insns.size()) {
                        val next = insns[k]
                        when (next) {
                            is FrameNode -> {
                                foundFrame = true
                                break
                            }
                            is LabelNode, is LineNumberNode -> k++
                            else -> break
                        }
                    }
                    if (!foundFrame) return true
                }
            }
        }
        return false
    }

    private fun writeWithFrames(
        cn: ClassNode,
        classes: Map<String, ClassNode>,
        appLoader: ClassLoader,
        fallbackBytes: ByteArray?,
    ): ByteArray? {
        return try {
            val cw = JarClassWriter(ClassWriter.COMPUTE_FRAMES, classes, appLoader)
            cn.accept(cw)
            cw.toByteArray()
        } catch (e: Throwable) {
            try {
                val cw = JarClassWriter(ClassWriter.COMPUTE_MAXS, classes, appLoader)
                cn.accept(cw)
                cw.toByteArray()
            } catch (_: Throwable) {
                fallbackBytes ?: runCatching {
                    ClassWriter(0).apply { cn.accept(this) }.toByteArray()
                }.getOrNull()
            }
        }
    }

    /**
     * ASM [ClassWriter] whose [getCommonSuperClass] resolves types against both
     * the in-memory extension classes and [appLoader] without initializing them.
     */
    private class JarClassWriter(
        flags: Int,
        private val classes: Map<String, ClassNode>,
        private val appLoader: ClassLoader,
    ) : ClassWriter(flags) {

        override fun getCommonSuperClass(type1: String, type2: String): String {
            if (type1 == type2) return type1
            if (type1 == "java/lang/Object" || type2 == "java/lang/Object") return "java/lang/Object"
            if (type1.startsWith("[") || type2.startsWith("[")) return "java/lang/Object"

            if (isAssignable(type1, type2)) return type2
            if (isAssignable(type2, type1)) return type1
            if (isInterface(type1) || isInterface(type2)) return "java/lang/Object"

            var cur: String? = type1
            var depth = 0
            while (cur != null && cur != "java/lang/Object" && depth < 64) {
                if (isAssignable(type2, cur)) return cur
                cur = superNameOf(cur)
                depth++
            }
            return "java/lang/Object"
        }

        private fun isInterface(internalName: String): Boolean {
            classes["$internalName.class"]?.let { return (it.access and Opcodes.ACC_INTERFACE) != 0 }
            return runCatching {
                Class.forName(internalName.replace('/', '.'), false, appLoader).isInterface
            }.getOrDefault(false)
        }

        private fun superNameOf(internalName: String): String? {
            classes["$internalName.class"]?.let { return it.superName }
            return runCatching {
                Class.forName(internalName.replace('/', '.'), false, appLoader)
                    .superclass?.name?.replace('.', '/')
            }.getOrNull()
        }

        private fun interfacesOf(internalName: String): List<String> {
            classes["$internalName.class"]?.let { return it.interfaces }
            return runCatching {
                Class.forName(internalName.replace('/', '.'), false, appLoader)
                    .interfaces.map { it.name.replace('.', '/') }
            }.getOrDefault(emptyList())
        }

        private fun isAssignable(sub: String, sup: String): Boolean {
            if (sub == sup || sup == "java/lang/Object") return true
            val visited = HashSet<String>()
            val queue = java.util.ArrayDeque<String>()
            queue.add(sub)
            while (queue.isNotEmpty() && visited.size < 256) {
                val cur = queue.removeFirst()
                if (!visited.add(cur)) continue
                if (cur == sup) return true
                superNameOf(cur)?.let { queue.add(it) }
                for (iface in interfacesOf(cur)) queue.add(iface)
            }
            return false
        }
    }

    private fun objTypeOf(desc: String): String? =
        if (desc.length > 2 && desc.startsWith("L") && desc.endsWith(";")) desc.substring(1, desc.length - 1) else null

    private fun findDirectStoredTarget(insns: InsnList, slot: Int, start: Int): String? {
        var j = start
        while (j < insns.size()) {
            val n = insns[j]
            if (n is VarInsnNode && n.opcode == Opcodes.ASTORE && n.`var` == slot) return null
            if (n is VarInsnNode && n.opcode == Opcodes.ALOAD && n.`var` == slot) {
                var k = j + 1
                while (k < insns.size() && (insns[k] is LabelNode || insns[k] is LineNumberNode || insns[k] is FrameNode)) k++
                val next = if (k < insns.size()) insns[k] else null
                return when (next) {
                    is FieldInsnNode -> if (next.opcode == Opcodes.PUTSTATIC || next.opcode == Opcodes.PUTFIELD) objTypeOf(next.desc) else null
                    is TypeInsnNode -> if (next.opcode == Opcodes.CHECKCAST) next.desc else null
                    else -> null
                }
            }
            j++
        }
        return null
    }

    private fun findStoreType(insns: InsnList, slot: Int, start: Int): String? {
        var j = start
        while (j < insns.size()) {
            val n = insns[j]
            if (n is VarInsnNode && n.opcode == Opcodes.ALOAD && n.`var` == slot) {
                var k = j + 1
                while (k < insns.size()) {
                    val u = insns[k]
                    when (u) {
                        is FieldInsnNode -> {
                            if (u.opcode == Opcodes.PUTFIELD || u.opcode == Opcodes.PUTSTATIC) return u.owner
                            k++
                        }
                        is MethodInsnNode -> return null
                        is TypeInsnNode -> {
                            if (u.opcode == Opcodes.CHECKCAST) return u.desc
                            k++
                        }
                        is VarInsnNode -> k++
                        is LdcInsnNode -> k++
                        is InsnNode -> k++
                        is LabelNode, is LineNumberNode, is FrameNode -> k++
                        else -> return null
                    }
                }
            }
            j++
        }
        return null
    }
}
