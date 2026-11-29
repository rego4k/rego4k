package rego4k.unused

import kotlin.metadata.ClassKind
import kotlin.metadata.KmClass
import kotlin.metadata.KmClassifier
import kotlin.metadata.KmType
import kotlin.metadata.KmDeclarationContainer
import kotlin.metadata.MemberKind
import kotlin.metadata.Visibility
import kotlin.metadata.isConst
import kotlin.metadata.isData
import kotlin.metadata.isInline
import kotlin.metadata.isSecondary
import kotlin.metadata.jvm.KotlinClassMetadata
import kotlin.metadata.jvm.Metadata
import kotlin.metadata.jvm.fieldSignature
import kotlin.metadata.jvm.getterSignature
import kotlin.metadata.jvm.setterSignature
import kotlin.metadata.jvm.signature
import kotlin.metadata.kind
import kotlin.metadata.visibility
import org.objectweb.asm.ClassReader
import org.objectweb.asm.Handle
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import org.objectweb.asm.commons.ClassRemapper
import org.objectweb.asm.commons.Remapper
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.FieldInsnNode
import org.objectweb.asm.tree.InvokeDynamicInsnNode
import org.objectweb.asm.tree.LdcInsnNode
import org.objectweb.asm.tree.MethodInsnNode
import org.objectweb.asm.tree.MethodNode
import java.io.File
import java.net.URLClassLoader
import kotlin.system.exitProcess

/**
 * Finds the Kotlin declarations that nothing uses.
 *
 * Arguments: the class directories to check, the class directories that can use them (all the code of the build,
 * tests included), and the classpath for the supertypes outside the build. Each argument is a path list.
 * The program prints each unused declaration and exits with status 1 if there is one.
 *
 * A use is a read of a field, a call of a method, or a reference to a type, in the bytecode.
 * These are not uses: a write, a reference from the declaration itself (its accessors, recursion), and
 * a reference from the members that the compiler generates for a data class.
 * The check does not examine overrides (the supertype is used), `main` functions, constants and inline functions:
 * the compiler copies constants and inline functions into the code that uses them, so the bytecode has no reference.
 */
fun main(args: Array<String>) {
    val (checked, all, classpath) = args.map { arg -> arg.split(File.pathSeparator).filter { it.isNotEmpty() }.map(::File) }
    val classes = loadClasses(all)
    val loader = URLClassLoader((classpath + all).map { it.toURI().toURL() }.toTypedArray(), ClassLoader.getPlatformClassLoader())
    val unused = UnusedCode(classes, loader).find(loadClasses(checked).keys)
    unused.forEach { println("unused: $it") }
    if (unused.isNotEmpty()) {
        println("${unused.size} unused declarations. Delete them, or use them (a test of public API is a use).")
        exitProcess(1)
    }
}

private fun loadClasses(dirs: List<File>): Map<String, ClassNode> =
    dirs.filter { it.isDirectory }.flatMap { d -> d.walkTopDown().filter { it.extension == "class" }.toList() }
        .map { f -> ClassNode().also { ClassReader(f.readBytes()).accept(it, 0) } }
        .associateBy { it.name }

/** A field or a method: its owner class, name and descriptor (null for a field). Only its identity is used. */
@JvmInline
private value class Member(private val id: String) {
    constructor(owner: String, name: String, desc: String?) : this("$owner.$name${desc ?: ""}")
}

private class UnusedCode(private val classes: Map<String, ClassNode>, private val loader: ClassLoader) {

    /** Each member that the code reads or calls, with the methods that read or call it. */
    private val uses = HashMap<Member, MutableSet<Member>>()

    /** Each class, with the other classes that refer to it. */
    private val typeUses = HashMap<String, MutableSet<String>>()

    init {
        for (c in classes.values) {
            for (m in c.methods) {
                val user = Member(c.name, m.name, m.desc)
                fun use(owner: String, name: String, desc: String?) {
                    val target = resolve(owner, name, desc) ?: return
                    uses.getOrPut(target) { HashSet() } += user
                }
                fun use(h: Handle) = use(h.owner, h.name, if (h.tag <= Opcodes.H_PUTSTATIC) null else h.desc)
                for (insn in m.instructions) when (insn) {
                    is MethodInsnNode -> use(insn.owner, insn.name, insn.desc)
                    is FieldInsnNode -> if (insn.opcode == Opcodes.GETFIELD || insn.opcode == Opcodes.GETSTATIC) use(insn.owner, insn.name, null)
                    is InvokeDynamicInsnNode -> insn.bsmArgs.filterIsInstance<Handle>().forEach { use(it) }
                    is LdcInsnNode -> (insn.cst as? Handle)?.let { use(it) }
                }
            }
            val recorder = object : Remapper() {
                override fun map(internalName: String): String {
                    if (internalName != c.name) typeUses.getOrPut(internalName) { HashSet() } += c.name
                    return internalName
                }
            }
            val bytes = org.objectweb.asm.ClassWriter(0).also { c.accept(it) }.toByteArray()
            ClassReader(bytes).accept(ClassRemapper(ClassNode(), recorder), 0)
        }
    }

    /** The class that declares the member that `owner.name` refers to: [owner], or the supertype that it inherits from. */
    private fun resolve(owner: String, name: String, desc: String?): Member? {
        val c = classes[owner] ?: return null
        if (declares(c, name, desc)) return Member(owner, name, desc)
        return supertypes(c).firstNotNullOfOrNull { resolve(it, name, desc) }
    }

    private fun declares(c: ClassNode, name: String, desc: String?) =
        if (desc == null) c.fields.any { it.name == name } else c.methods.any { it.name == name && it.desc == desc }

    private fun supertypes(c: ClassNode) = listOfNotNull(c.superName) + c.interfaces

    /** True if a supertype of [c], in the build or not, has a method with this name and descriptor. */
    private fun overrides(c: ClassNode, name: String, desc: String): Boolean = supertypes(c).any { s ->
        val sc = classes[s]
        if (sc != null) sc.methods.any { it.name == name && it.desc == desc && it.access and Opcodes.ACC_PRIVATE == 0 } || overrides(sc, name, desc)
        else external(s, name, desc)
    }

    private fun external(type: String, name: String, desc: String): Boolean {
        val k = try { Class.forName(type.replace('/', '.'), false, loader) } catch (e: ClassNotFoundException) { return true }
        return generateSequence(listOf(k)) { level -> level.flatMap { listOfNotNull(it.superclass) + it.interfaces }.ifEmpty { null } }
            .flatten().any { t -> t.declaredMethods.any { it.name == name && Type.getMethodDescriptor(it) == desc } }
    }

    fun find(checked: Set<String>): List<String> = checked.mapNotNull { classes[it] }.flatMap { c ->
        val kotlin = metadata(c) ?: return@flatMap emptyList()
        val where = "${c.name.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }}${c.sourceFile}"
        // `Foo.` for a member of a class; nothing for a top-level declaration
        val prefix = if (kotlin is KmClass) c.name.substringAfterLast('/').replace('$', '.') + "." else ""
        val out = mutableListOf<String>()
        if (kotlin is KmClass && isUnusedClass(c, kotlin)) out += "$where: class ${prefix.removeSuffix(".")}"
        val dataGenerated = if (kotlin is KmClass && kotlin.isData) dataClassMembers(c, kotlin) else emptySet()
        val components = if (kotlin is KmClass && kotlin.isData)
            kotlin.constructors.firstOrNull { !it.isSecondary }?.valueParameters?.mapIndexed { i, p -> p.name to "component${i + 1}" }?.toMap().orEmpty()
        else emptyMap()

        for (f in kotlin.functions) {
            if (f.kind != MemberKind.DECLARATION || f.isInline || f.visibility == Visibility.LOCAL || f.name == "main") continue
            val sig = f.signature ?: continue
            if (overrides(c, sig.name, sig.descriptor)) continue
            val targets = setOf(Member(c.name, sig.name, sig.descriptor)) + defaults(c, sig.name)
            if (!isUsed(targets, targets + dataGenerated)) {
                // name the overload by its parameter types if the name has more than one
                val params = if (kotlin.functions.count { it.name == f.name } > 1)
                    Type.getArgumentTypes(sig.descriptor).joinToString(", ", "(", ")") { it.className.substringAfterLast('.') } else ""
                out += "$where: fun $prefix${receiver(f.receiverParameterType)}${f.name}$params"
            }
        }
        for (p in kotlin.properties) {
            if (p.kind != MemberKind.DECLARATION || p.isConst || p.visibility == Visibility.LOCAL) continue
            if (p.getterSignature?.let { overrides(c, it.name, it.descriptor) } == true) continue
            val accessors = listOfNotNull(p.getterSignature, p.setterSignature).map { Member(c.name, it.name, it.descriptor) }
            // The compiler puts the fields of a companion object's properties in the outer class.
            val fieldOwner = if (kotlin is KmClass && kotlin.kind == ClassKind.COMPANION_OBJECT) c.name.substringBeforeLast('$') else c.name
            val fields = listOfNotNull(p.fieldSignature?.name, "${p.name}\$delegate".takeIf { n -> classes[fieldOwner]?.fields?.any { it.name == n } == true })
                .map { Member(fieldOwner, it, null) }
            val component = components[p.name]?.let { n -> c.methods.filter { it.name == n }.map { Member(c.name, it.name, it.desc) } }.orEmpty()
            val targets = (accessors + fields + component).toSet()
            if (targets.isNotEmpty() && !isUsed(targets, targets + dataGenerated)) out += "$where: val $prefix${receiver(p.receiverParameterType)}${p.name}"
        }
        out
    }

    /** `String.` for an extension on `String`; nothing for a declaration that is not an extension. */
    private fun receiver(type: KmType?) = (type?.classifier as? KmClassifier.Class)?.name?.substringAfterLast('/')?.let { "$it." } ?: ""

    /** True if a method outside [excluded] uses one of [targets]. */
    private fun isUsed(targets: Set<Member>, excluded: Set<Member>) = targets.any { t -> uses[t].orEmpty().any { it !in excluded } }

    /** The `name$default` methods that the compiler makes for a function with default arguments. */
    private fun defaults(c: ClassNode, name: String) =
        c.methods.filter { it.name == "$name\$default" }.map { Member(c.name, it.name, it.desc) }

    /**
     * The members that the compiler makes for a data class. Their references to the properties are not uses.
     * A member that the source declares, for example its own `toString`, is not in the set.
     */
    private fun dataClassMembers(c: ClassNode, k: KmClass): Set<Member> {
        val declared = k.functions.filter { it.kind == MemberKind.DECLARATION }.mapNotNull { it.signature?.name }.toSet()
        return c.methods
            .filter { it.name in setOf("equals", "hashCode", "toString", "copy", "copy\$default") || it.name.matches(Regex("component\\d+")) }
            .filter { it.name !in declared }
            .map { Member(c.name, it.name, it.desc) }.toSet()
    }

    private fun isUnusedClass(c: ClassNode, k: KmClass): Boolean {
        if (k.kind == ClassKind.COMPANION_OBJECT || k.visibility == Visibility.LOCAL) return false
        // a use from the class itself or from a class nested in it does not count
        return typeUses[c.name].orEmpty().none { it != c.name && !it.startsWith(c.name + "$") }
    }

    private fun metadata(c: ClassNode): KmDeclarationContainer? {
        val a = c.visibleAnnotations?.firstOrNull { it.desc == "Lkotlin/Metadata;" } ?: return null
        val v = a.values.chunked(2).associate { (k, v) -> k as String to v }
        @Suppress("UNCHECKED_CAST")
        val md = Metadata(
            kind = v["k"] as Int?,
            metadataVersion = (v["mv"] as List<Int>?)?.toIntArray(),
            data1 = (v["d1"] as List<String>?)?.toTypedArray(),
            data2 = (v["d2"] as List<String>?)?.toTypedArray(),
            extraString = v["xs"] as String?,
            packageName = v["pn"] as String?,
            extraInt = v["xi"] as Int?,
        )
        return when (val k = KotlinClassMetadata.readLenient(md)) {
            is KotlinClassMetadata.Class -> k.kmClass
            is KotlinClassMetadata.FileFacade -> k.kmPackage
            is KotlinClassMetadata.MultiFileClassPart -> k.kmPackage
            else -> null
        }
    }
}
