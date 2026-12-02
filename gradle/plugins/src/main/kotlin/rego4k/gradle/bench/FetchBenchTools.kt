package rego4k.gradle.bench

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction

/**
 * Downloads the pinned GraalVM JDK of the [graalRelease] and d3 into the [directory], and examines their checksums.
 * This task works on Linux and macOS. If the [graalHome] is set, the task makes a symlink to that installation instead.
 *
 * The task has no outputs, so it always runs. If a tool is there, the task does not download it again.
 */
abstract class FetchBenchTools : DefaultTask() {
    /** The version of the GraalVM release, for example `25.6.5.1`. */
    @get:Input
    abstract val graalRelease: Property<String>

    /** The path of a GraalVM JDK that is installed in a different location (`GRAALVM_HOME`). */
    @get:Input
    @get:Optional
    abstract val graalHome: Property<String>

    /** The directory of the benchmark tools: `<root>/.bench-tools`. */
    @get:Internal
    abstract val directory: DirectoryProperty

    @TaskAction
    fun fetch() {
        val dir = directory.get().asFile
        link(dir.resolve("graalvm"), graalHome.orNull)
        download("https://repo1.maven.org/maven2/org/webjars/npm/d3/7.9.2/d3-7.9.2.jar", dir.resolve("d3.jar"),
            "8146e1c1eef5f55b4e0ee4e2abe401b57f6be783cedf991cfce39ec9a5337445", logger)
        if (!dir.resolve("graalvm/bin/java").exists() && !dir.resolve("graalvm/Contents/Home/bin/java").exists()) {
            val graalOs = if (os == "darwin") "macos" else "linux"
            val tgz = temporaryDir.resolve("graalvm.tar.gz")
            download("https://github.com/graalvm/graalvm-ce-builds/releases/download/graal-${graalRelease.get()}/" +
                "graalvm-community-jdk-25i6-25.0.5.1_${graalOs}-${if (arm) "aarch64" else "x64"}_bin.tar.gz", tgz, null, logger)
            val g = dir.resolve("graalvm").apply { mkdirs() }
            check(ProcessBuilder("tar", "-xzf", tgz.absolutePath, "-C", g.absolutePath, "--strip-components=1").inheritIO().start().waitFor() == 0)
            tgz.delete()
        }
    }
}
