package rego4k.gradle.soak

import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.FileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.util.Properties

/**
 * Writes the facts of the build that the soak run needs to run PIT on each library module, to the properties [file].
 * The soak run starts PIT itself, one package at a time. Thus it needs the classpath of [pit], the [excludedTests], and
 * for each [targets] module its classes, sources, test classpath, directory and system properties.
 */
abstract class MutationTargets : DefaultTask() {
    /** The classpath of PIT: its command line and its plugin for JUnit 5. */
    @get:Classpath
    abstract val pit: ConfigurableFileCollection

    /** The patterns of the test classes that PIT does not run. */
    @get:Input
    abstract val excludedTests: ListProperty<String>

    @get:Nested
    abstract val targets: ListProperty<MutationTarget>

    @get:OutputFile
    abstract val file: RegularFileProperty

    @TaskAction
    fun write() {
        fun paths(files: Iterable<File>) = files.joinToString(File.pathSeparator) { it.absolutePath }
        val properties = Properties()
        properties["pit.classpath"] = paths(pit)
        properties["pit.excludedTests"] = excludedTests.get().joinToString(",")
        properties["modules"] = targets.get().joinToString(",") { it.name }
        for (t in targets.get()) {
            properties["${t.name}.directory"] = t.directory
            properties["${t.name}.classes"] = paths(t.classes)
            properties["${t.name}.sources"] = paths(t.sources)
            properties["${t.name}.classpath"] = paths(t.classpath)
            properties["${t.name}.jvmArgs"] = t.jvmArgs.joinToString(",")
        }
        file.get().asFile.writer().use { properties.store(it, "The targets of PIT for the soak run. The task mutationTargets writes this file.") }
    }
}

/**
 * A library module that PIT mutates. PIT runs in the [directory], with the tests on the [classpath], and gives
 * [jvmArgs] to the JVM of each test. It mutates the [classes], and shows the lines of the [sources].
 */
class MutationTarget(
    @get:Input
    val name: String,
    @get:Input
    val directory: String,
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    val classes: FileCollection,
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    val sources: FileCollection,
    @get:Classpath
    val classpath: FileCollection,
    @get:Input
    val jvmArgs: List<String>,
)
