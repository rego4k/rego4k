package rego4k.soak.batches

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class BatchesTest {
    @TempDir
    lateinit var dir: File

    private fun classFile(classes: File, name: String, bytes: Long) =
        File(classes, name.replace('.', '/') + ".class").apply { parentFile.mkdirs(); writeBytes(ByteArray(bytes.toInt())) }

    private fun target(name: String, vararg classes: Pair<String, Long>): Target {
        val dir = File(dir, name)
        classes.forEach { (c, bytes) -> classFile(dir, c, bytes) }
        return Target(name, this.dir, listOf(dir, File(this.dir, "missing")), emptyList(), listOf(File("a.jar"), File("b.jar")), listOf("-Xmx2g", "-Dx=y"))
    }

    @Test
    fun `small packages that follow each other make one batch, and the smallest batch comes first`() {
        val core = target("core", "rego4k.values.Num" to 100, "rego4k.values.Num\$Companion" to 50, "rego4k.values.Str" to 10,
            "rego4k.caches.Cache" to 20, "rego4k.compiler.Compiler" to MAX_BYTES - 100)
        val batches = batches(listOf(core))
        assertEquals(listOf("core/rego4k.values", "core/rego4k.caches+1"), batches.map { it.id })
        assertEquals(listOf(listOf("rego4k.values"), listOf("rego4k.caches", "rego4k.compiler")), batches.map { it.packages })
        assertEquals(listOf(160L, MAX_BYTES - 80), batches.map { it.bytes })
        assertEquals(listOf("rego4k.values.Num", "rego4k.values.Num\$*", "rego4k.values.Str", "rego4k.values.Str\$*"), batches[0].patterns)
        assertEquals("rego4k.compiler", batches[1].packageOf("rego4k.compiler.Compiler"))
        assertEquals("mutation/core_rego4k.caches_1", directory(batches[1].id))
    }

    @Test
    fun `a focus keeps only the classes of the packages that its targets examine, and PIT runs only their tests`() {
        val core = target("core", "rego4k.partial.Eval" to 100, "rego4k.partial.forms.OpaForm" to 50, "rego4k.partialities.X" to 10, "rego4k.values.Num" to 10)
        val focus = Focus(Regex("partial"), listOf("rego4k.partial"))
        val batches = batches(listOf(core), focus)
        assertEquals(listOf("rego4k.partial.Eval", "rego4k.partial.forms.OpaForm"), batches.flatMap { it.classes })
        val command = pitCommand("java", Targets(emptyList(), emptyList(), listOf(core)), batches.first(), 1, File(dir, "out"), focus)
        assertEquals("rego4k.partial.*,rego4k.mutation.*", command[command.indexOf("--targetTests") + 1])
        assertEquals("-Xmx2g,-Dx=y,-Dfuzz.targets=partial", command[command.indexOf("--jvmArgs") + 1])
    }

    @Test
    fun `a large package has parts, and no class is in two parts`() {
        val big = MAX_BYTES / 2 + 1
        val core = target("core", "rego4k.evaluator.A" to big, "rego4k.evaluator.B" to big, "rego4k.evaluator.C" to MAX_BYTES * 2)
        val batches = batches(listOf(core))
        assertEquals(listOf("core/rego4k.evaluator#1of3", "core/rego4k.evaluator#2of3", "core/rego4k.evaluator#3of3"), batches.map { it.id })
        assertEquals(listOf(listOf("rego4k.evaluator.A"), listOf("rego4k.evaluator.B"), listOf("rego4k.evaluator.C")), batches.map { it.classes })
        assertEquals("rego4k.evaluator#2of3", batches[1].packageOf("rego4k.evaluator.B"))
        assertEquals("mutation/core_rego4k.evaluator_1of3", directory(batches[0].id))
    }

    @Test
    fun `the command of PIT mutates the classes of the batch with the tests of the target`() {
        val target = target("core", "rego4k.values.Num" to 10)
        val targets = Targets(listOf(File("pit.jar"), File("junit5.jar")), listOf("*ReadmeTest", "*PackageDependenciesTest"), listOf(target))
        val out = File(dir, "out")
        val command = pitCommand("java", targets, batches(targets.modules).single(), 3, out)
        fun after(option: String) = command[command.indexOf(option) + 1]
        assertEquals("pit.jar${File.pathSeparator}junit5.jar", after("-cp"))
        assertEquals("rego4k.values.Num,rego4k.values.Num\$*", after("--targetClasses"))
        assertEquals("*ReadmeTest,*PackageDependenciesTest", after("--excludedTestClasses"))
        assertEquals("3", after("--threads"))
        assertEquals("-Xmx2g,-Dx=y", after("--jvmArgs"))
        assertEquals(listOf("a.jar", "b.jar").map { File(it).absolutePath }, File(after("--classPathFile")).readLines())
        assertTrue("--failWhenNoMutations=false" in command)
    }

    @Test
    fun `PIT gets a thread for each 3 GB, at most a third of the processors, and waits below 6 GB`() {
        val gb = 1024L * 1024 * 1024
        assertEquals(0, pitThreads(MINIMUM_BYTES - 1, 12))
        assertEquals(2, pitThreads(6 * gb, 12))
        assertEquals(3, pitThreads(11 * gb, 12))
        assertEquals(4, pitThreads(64 * gb, 12))
        assertEquals(1, pitThreads(64 * gb, 2))
    }

    @Test
    fun `the targets come from the file of the build`() {
        val file = File(dir, "targets.properties")
        file.writeText(
            """
            pit.classpath=/p/pit.jar:/p/junit5.jar
            pit.excludedTests=*ReadmeTest
            modules=core
            core.directory=/m/core
            core.classes=/m/core/classes
            core.sources=/m/core/src
            core.classpath=/m/core/test:/m/core/classes
            core.jvmArgs=-Xmx2g,-Da=b
            """.trimIndent(),
        )
        val targets = Targets.read(file)
        assertEquals(listOf(File("/p/pit.jar"), File("/p/junit5.jar")), targets.pit)
        assertEquals(listOf("*ReadmeTest"), targets.excludedTests)
        val core = targets.modules.single()
        assertEquals(listOf("core", "/m/core", "[/m/core/classes]", "[/m/core/src]", "[/m/core/test, /m/core/classes]", "[-Xmx2g, -Da=b]"),
            listOf(core.name, core.directory.path, core.classes.toString(), core.sources.toString(), core.classpath.toString(), core.jvmArgs.toString()))
    }
}
