package rego4k.gradle.bench

import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Exec
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import java.io.File

/**
 * Runs the [mainClass] on the GraalVM JDK in the [benchTools], with the [jvmArgs] and then the arguments of the task.
 *
 * `fetchBenchTools` installs the JDK. Thus the JDK can be absent when Gradle configures the task, and the task finds the
 * `java` executable only when it runs. A `JavaExec` task cannot do this: the configuration cache examines its executable
 * when it stores the task.
 */
abstract class GraalJavaExec : Exec() {
    /** The directory of the benchmark tools: `<root>/.bench-tools`. */
    @get:Internal
    abstract val benchTools: DirectoryProperty

    @get:Classpath
    abstract val classpath: ConfigurableFileCollection

    @get:Input
    abstract val mainClass: Property<String>

    @get:Input
    abstract val jvmArgs: ListProperty<String>

    @TaskAction
    override fun exec() {
        executable = graalJava(benchTools.get().asFile)
        setArgs(jvmArgs.get() + listOf("-cp", classpath.asPath, mainClass.get()) + args.orEmpty())
        super.exec()
    }
}

/** The `java` executable of the GraalVM JDK in the [benchTools]. On macOS, the JDK is in the directory `Contents/Home`. */
internal fun graalJava(benchTools: File): String =
    listOf("graalvm/bin/java", "graalvm/Contents/Home/bin/java").map { benchTools.resolve(it) }
        .let { c -> c.firstOrNull { it.exists() } ?: c[0] }.absolutePath
