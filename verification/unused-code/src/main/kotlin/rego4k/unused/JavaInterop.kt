package rego4k.unused

import kotlin.metadata.ClassKind
import kotlin.metadata.KmClass
import kotlin.metadata.KmDeclarationContainer
import kotlin.metadata.MemberKind
import kotlin.metadata.Modality
import kotlin.metadata.Visibility
import kotlin.metadata.declaresDefaultValue
import kotlin.metadata.isData
import kotlin.metadata.isInline
import kotlin.metadata.isOperator
import kotlin.metadata.isValue
import kotlin.metadata.jvm.KotlinClassMetadata
import kotlin.metadata.jvm.Metadata
import kotlin.metadata.jvm.signature
import kotlin.metadata.kind
import kotlin.metadata.modality
import kotlin.metadata.visibility
import org.objectweb.asm.ClassReader
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.MethodNode
import java.io.File
import kotlin.system.exitProcess

/**
 * Checks public, non-volatile Kotlin APIs in a library module for common Java interoperability mistakes:
 * 1. Public `@JvmInline value class`: constructors are private and callers get hyphen-mangled JVM names.
 * 2. Public class whose parameterized public Kotlin constructors are all synthetic in JVM bytecode.
 * 3. Public non-synthetic JVM method with a hyphen (`-`) in its name without a Java-callable counterpart.
 * 4. Public `Companion` `operator fun invoke` missing `@JvmStatic`.
 * 5. Public non-abstract, non-override function or constructor with trailing default parameters missing `@JvmOverloads`.
 *
 * Declarations marked `@Rego4kVolatile` are exempt because they are not part of the stable public API.
 */
fun main(args: Array<String>) {
    val dirs = args[0].split(File.pathSeparator).filter { it.isNotEmpty() }.map(::File)
    val classes = dirs.filter { it.isDirectory }
        .flatMap { d -> d.walkTopDown().filter { it.extension == "class" }.toList() }
        .map { f -> ClassNode().also { ClassReader(f.readBytes()).accept(it, 0) } }
        .associateBy { it.name }
    val issues = JavaInteropChecker(classes).check()
    issues.forEach { println("java-interop: $it") }
    if (issues.isNotEmpty()) {
        println("${issues.size} Java interop issues. Add @JvmOverloads/@JvmStatic, replace @JvmInline value class, or mark internal API @Rego4kVolatile.")
        exitProcess(1)
    }
}

private class JavaInteropChecker(private val classes: Map<String, ClassNode>) {
    private val volatileDesc = "Lrego4k/optins/Rego4kVolatile;"

    fun check(): List<String> = classes.values.sortedBy { it.name }.flatMap { c ->
        if (c.access and Opcodes.ACC_PUBLIC == 0 || isVolatile(c)) return@flatMap emptyList()
        val kotlin = readMetadata(c) ?: return@flatMap emptyList()
        if (kotlin is KmClass && kotlin.visibility != Visibility.PUBLIC) return@flatMap emptyList()
        val outer = outerClass(c)
        if (outer != null && (outer.access and Opcodes.ACC_PUBLIC == 0 || isVolatile(outer))) return@flatMap emptyList()

        val issues = mutableListOf<String>()
        val where = location(c)
        val ownerName = c.name.substringAfterLast('/').replace('$', '.')

        if (kotlin is KmClass) {
            checkValueClass(where, ownerName, kotlin, issues)
            checkConstructors(where, ownerName, c, kotlin, issues)
            checkMangledMethods(where, ownerName, c, kotlin, issues)
            if (kotlin.kind == ClassKind.COMPANION_OBJECT && outer != null) {
                checkCompanionInvoke(where, ownerName, outer, c, kotlin, issues)
            }
        }
        checkMissingOverloads(where, ownerName, c, kotlin, issues)
        issues
    }

    private fun checkValueClass(where: String, ownerName: String, kotlin: KmClass, issues: MutableList<String>) {
        if (kotlin.isValue) {
            issues += "$where: class $ownerName is a public @JvmInline value class (uncallable constructor and mangled callers in Java)"
        }
    }

    private fun checkConstructors(where: String, ownerName: String, c: ClassNode, kotlin: KmClass, issues: MutableList<String>) {
        if (kotlin.kind != ClassKind.CLASS || kotlin.modality == Modality.ABSTRACT || kotlin.modality == Modality.SEALED) return
        val publicCtors = kotlin.constructors.filter { it.visibility == Visibility.PUBLIC }
        if (publicCtors.isEmpty()) return

        val jvmPublicCtors = c.methods.filter {
            it.name == "<init>" && it.access and Opcodes.ACC_PUBLIC != 0 && it.access and Opcodes.ACC_SYNTHETIC == 0
        }
        if (publicCtors.any { it.valueParameters.isNotEmpty() } && jvmPublicCtors.none { Type.getArgumentTypes(it.desc).isNotEmpty() }) {
            issues += "$where: class $ownerName has no non-synthetic parameterized public constructor for Java"
        }

        for (ctor in publicCtors) {
            val sig = ctor.signature ?: continue
            val jvmMethod = c.methods.firstOrNull { it.name == sig.name && it.desc == sig.descriptor }
            if (jvmMethod != null && isVolatile(jvmMethod)) continue
            if (ctor.valueParameters.lastOrNull()?.declaresDefaultValue != true) continue
            val arity = Type.getArgumentTypes(sig.descriptor).size
            val hasShorter = jvmPublicCtors.any { Type.getArgumentTypes(it.desc).size < arity }
            if (!hasShorter) {
                issues += "$where: constructor $ownerName(${ctor.valueParameters.size} params) has trailing default arguments but no @JvmOverloads"
            }
        }
    }

    private fun checkMangledMethods(where: String, ownerName: String, c: ClassNode, kotlin: KmClass, issues: MutableList<String>) {
        val dataAuto = if (kotlin.isData) setOf("copy") else emptySet()
        val unmangledNames = c.methods.filter {
            it.access and Opcodes.ACC_PUBLIC != 0 && it.access and Opcodes.ACC_SYNTHETIC == 0 && '-' !in it.name
        }.map { it.name }.toSet()
        val hasJavaDurationBridge = c.methods.any {
            it.access and Opcodes.ACC_PUBLIC != 0 &&
                it.access and Opcodes.ACC_SYNTHETIC == 0 &&
                '-' !in it.name &&
                Type.getReturnType(it.desc).className == "java.time.Duration"
        }
        for (m in c.methods) {
            if (m.access and Opcodes.ACC_PUBLIC == 0 || m.access and Opcodes.ACC_SYNTHETIC != 0) continue
            if (isVolatile(m) || '-' !in m.name) continue
            val base = m.name.substringBefore('-')
            if (base in dataAuto || base.matches(Regex("component\\d+"))) continue
            if (base in unmangledNames) continue
            if (hasJavaDurationBridge && Type.getReturnType(m.desc) == Type.LONG_TYPE) continue
            issues += "$where: method $ownerName.${m.name} is mangled with a hyphen and uncallable from Java"
        }
    }

    private fun checkCompanionInvoke(where: String, ownerName: String, outer: ClassNode, c: ClassNode, kotlin: KmClass, issues: MutableList<String>) {
        for (f in kotlin.functions) {
            if (f.kind != MemberKind.DECLARATION || f.visibility != Visibility.PUBLIC || !f.isOperator || f.name != "invoke" || f.isInline) continue
            val sig = f.signature ?: continue
            val jvmMethod = c.methods.firstOrNull { it.name == sig.name && it.desc == sig.descriptor }
            if (jvmMethod != null && isVolatile(jvmMethod)) continue
            val hasStatic = outer.methods.any {
                it.name == sig.name && it.desc == sig.descriptor && it.access and Opcodes.ACC_STATIC != 0 && it.access and Opcodes.ACC_PUBLIC != 0
            }
            if (!hasStatic) {
                issues += "$where: $ownerName.invoke is missing @JvmStatic (Java callers must write .Companion.invoke)"
            }
        }
    }

    private fun checkMissingOverloads(where: String, ownerName: String, c: ClassNode, kotlin: KmDeclarationContainer, issues: MutableList<String>) {
        if (kotlin is KmClass && kotlin.kind == ClassKind.INTERFACE) return
        val isCompanion = kotlin is KmClass && kotlin.kind == ClassKind.COMPANION_OBJECT
        for (f in kotlin.functions) {
            if (f.kind != MemberKind.DECLARATION || f.visibility != Visibility.PUBLIC || f.isInline) continue
            if (f.modality == Modality.ABSTRACT) continue
            if (f.valueParameters.lastOrNull()?.declaresDefaultValue != true) continue
            val sig = f.signature ?: continue
            val jvmMethod = c.methods.firstOrNull { it.name == sig.name && it.desc == sig.descriptor } ?: continue
            if (jvmMethod.access and Opcodes.ACC_PUBLIC == 0 || jvmMethod.access and Opcodes.ACC_SYNTHETIC != 0 || isVolatile(jvmMethod)) continue
            if (isCompanion && f.name == "copy") continue
            val arity = Type.getArgumentTypes(sig.descriptor).size
            val hasShorter = c.methods.any {
                it.name == sig.name &&
                    it.access and Opcodes.ACC_PUBLIC != 0 &&
                    it.access and Opcodes.ACC_SYNTHETIC == 0 &&
                    Type.getArgumentTypes(it.desc).size < arity
            }
            if (!hasShorter) {
                val prefix = if (kotlin is KmClass) "$ownerName." else ""
                issues += "$where: fun $prefix${f.name} has trailing default arguments but no @JvmOverloads"
            }
        }
    }

    private fun outerClass(c: ClassNode): ClassNode? {
        val idx = c.name.lastIndexOf('$')
        return if (idx > 0) classes[c.name.substring(0, idx)] else null
    }

    private fun location(c: ClassNode): String {
        val pkg = c.name.substringBeforeLast('/', "")
        return if (pkg.isEmpty()) c.sourceFile.orEmpty() else "$pkg/${c.sourceFile.orEmpty()}"
    }

    private fun isVolatile(c: ClassNode): Boolean =
        c.visibleAnnotations.orEmpty().any { it.desc == volatileDesc } ||
            c.invisibleAnnotations.orEmpty().any { it.desc == volatileDesc }

    private fun isVolatile(m: MethodNode): Boolean =
        m.visibleAnnotations.orEmpty().any { it.desc == volatileDesc } ||
            m.invisibleAnnotations.orEmpty().any { it.desc == volatileDesc }

    private fun readMetadata(c: ClassNode): KmDeclarationContainer? {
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
