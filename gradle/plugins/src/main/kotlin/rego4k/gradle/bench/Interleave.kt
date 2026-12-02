package rego4k.gradle.bench

import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.TaskAction

/**
 * Runs the Interleave driver (`rego4k.benchmark.timings.InterleaveKt`). The driver starts the [workers] and runs them
 * interleaved, one chunk at a time. Before the run, the task deletes the results of an earlier run in the [results]
 * directory. Thus the report of this run does not merge them.
 *
 * The arguments of the task go to the driver: the [directories], the flags of the driver, and `-PbenchArgs`. Then the
 * task adds the arguments of each worker: the [directories], the flags of the worker, the [workerFlags] and
 * `-PworkerArgs`.
 */
abstract class Interleave : JavaExec() {
    @get:Internal
    abstract val results: DirectoryProperty

    /** The directories that the driver and each worker get first: the conformance suite, the results and the tools. */
    @get:Input
    abstract val directories: ListProperty<String>

    @get:Internal
    abstract val workers: ListProperty<Worker>

    /** The `java` executable of the workers on [Worker.Jdk.HOTSPOT]. */
    @get:Internal
    abstract val hotspotJava: Property<String>

    /** The directory of the benchmark tools: `<root>/.bench-tools`. The workers on [Worker.Jdk.GRAALVM] use its JDK. */
    @get:Internal
    abstract val benchTools: DirectoryProperty

    /** The flags of each worker: the flags of the task, and then `-PworkerArgs`. These flags replace the flags of a worker. */
    @get:Input
    abstract val workerFlags: ListProperty<String>

    init {
        group = "benchmark"
        mainClass.set("rego4k.benchmark.timings.InterleaveKt")
    }

    @TaskAction
    override fun exec() {
        listOf("native.json", "native-tuned.json", "jvm.json", "jvm-hotspot.json", "report.html").forEach { results.file(it).get().asFile.delete() }
        args(workers.get().flatMap { w ->
            val java = when (w.jdk) {
                Worker.Jdk.HOTSPOT -> hotspotJava.get()
                Worker.Jdk.GRAALVM -> graalJava(benchTools.get().asFile)
            }
            listOf("--worker", w.name, java, "-Xmx${w.heap}", "-Xss512m") + w.jvm +
                listOf("-cp", classpath.asPath, "rego4k.benchmark.timings.${w.main}") + directories.get() + w.flags + workerFlags.get()
        })
        super.exec()
    }
}
