package rego4k.opa.commandline

import rego4k.bundles.Bundle
import rego4k.opa.Opa
import rego4k.opa.OpaException
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.inputStream
import kotlin.io.path.outputStream
import kotlin.io.path.readText

/**
 * An [Opa] that runs the `opa` binary on the command line. [binary] is the path of the binary. The name `opa` finds
 * the binary on the `PATH`.
 *
 * Each call writes its files to a new temporary directory, and deletes the directory before it returns.
 * The bundle goes to OPA as `in.tar.gz`, and OPA runs in the temporary directory. Thus the paths that OPA sees are the
 * same for each call. This is necessary for a deterministic result, because `opa build -t wasm` writes the path of
 * each module into the wasm module. If the paths held the temporary directory, each call would give other bytes.
 */
class CommandLineOpa(private val binary: String) : Opa {
    /**
     * Runs `opa build -b -t wasm -e <entrypoint>... -o out.tar.gz in.tar.gz`. With the same bundle and the same version
     * of OPA, the result has the same bytes.
     */
    override fun buildWasm(bundle: Bundle, entrypoints: List<String>): Bundle {
        val dir = Files.createTempDirectory("rego4k-opa-")
        try {
            dir.resolve("in.tar.gz").outputStream().use { bundle.write(it) }
            run(dir, listOf("build", "-b", "-t", "wasm") + entrypoints.flatMap { listOf("-e", it) } + listOf("-o", "out.tar.gz", "in.tar.gz"))
            return dir.resolve("out.tar.gz").inputStream().use { Bundle.read(it) }
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    /** Runs `opa` with [args] in [dir]. If `opa` does not start, or if it fails, this function throws an [OpaException]. */
    private fun run(dir: Path, args: List<String>) {
        val output = dir.resolve("opa.out")
        val command = listOf(binary) + args
        val process = try {
            ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true).redirectOutput(output.toFile()).start()
        } catch (e: IOException) {
            throw OpaException("cannot start $binary: ${e.message}", e)
        }
        val exitCode = process.waitFor()
        if (exitCode != 0) throw OpaException("${command.joinToString(" ")} failed with exit code $exitCode: ${output.readText().trim()}")
    }
}

/** The [Opa] that runs the `opa` binary at [binary] on the command line. The default finds `opa` on the `PATH`. See [CommandLineOpa]. */
fun Opa.Companion.cli(binary: String = "opa"): Opa = CommandLineOpa(binary)
