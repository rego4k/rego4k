package rego4k.soak.batches

import java.io.File
import java.util.Properties

/**
 * A library module that PIT mutates. PIT runs in the [directory], with the tests on the [classpath], and gives [jvmArgs]
 * to the JVM of each test. It mutates the [classes], and shows the lines of the [sources].
 */
class Target(val name: String, val directory: File, val classes: List<File>, val sources: List<File>, val classpath: List<File>, val jvmArgs: List<String>)

/** The facts of the build for PIT: the classpath of [pit], the [excludedTests], and the [modules] to mutate. */
class Targets(val pit: List<File>, val excludedTests: List<String>, val modules: List<Target>) {
    companion object {
        /** Reads the [file] that the task `mutationTargets` writes. */
        fun read(file: File): Targets {
            val p = Properties().apply { file.reader().use { load(it) } }
            fun paths(key: String) = p.getProperty(key).split(File.pathSeparator).filter { it.isNotEmpty() }.map(::File)
            fun list(key: String) = p.getProperty(key).split(',').filter { it.isNotEmpty() }
            val modules = list("modules").map { m ->
                Target(m, File(p.getProperty("$m.directory")), paths("$m.classes"), paths("$m.sources"), paths("$m.classpath"), list("$m.jvmArgs"))
            }
            return Targets(paths("pit.classpath"), list("pit.excludedTests"), modules)
        }
    }
}
