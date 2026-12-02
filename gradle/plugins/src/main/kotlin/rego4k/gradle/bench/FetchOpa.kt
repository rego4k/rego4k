package rego4k.gradle.bench

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.nio.file.Files

/**
 * Downloads the opa binary of the [release] into `<directory>/opa`, and examines its published checksum. If the
 * [binary] is set, the task makes a symlink to that binary instead. The task does not write over a symlink, because
 * its target is not in the [directory].
 *
 * The task has no outputs, so it always runs. If the binary has the correct version, the task does nothing.
 */
abstract class FetchOpa : DefaultTask() {
    /** The tag of the OPA release, for example `v1.23.0`. */
    @get:Input
    abstract val release: Property<String>

    /** The path of an opa binary that is installed in a different location (`OPA_BIN`). */
    @get:Input
    @get:Optional
    abstract val binary: Property<String>

    /** The directory of the benchmark tools: `<root>/.bench-tools`. */
    @get:Internal
    abstract val directory: DirectoryProperty

    @TaskAction
    fun fetch() {
        val dir = directory.get().asFile.apply { mkdirs() }
        val opa = dir.resolve("opa")
        link(opa, binary.orNull)
        if (Files.isSymbolicLink(opa.toPath()) || opa.exists() && hasOpaVersion(opa)) return
        opa.delete()
        val asset = "opa_${os}_${if (arm) "arm64" else "amd64"}" + (if (os == "linux") "_static" else "")
        download("https://github.com/open-policy-agent/opa/releases/download/${release.get()}/$asset", opa, null, logger)
        opa.setExecutable(true)
    }

    /** Returns true if `opa version` of [opa] gives the version of the [release]. */
    private fun hasOpaVersion(opa: File): Boolean {
        val process = ProcessBuilder(opa.absolutePath, "version").redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().readText()
        return process.waitFor() == 0 && text.lines().contains("Version: ${release.get().removePrefix("v")}")
    }
}
