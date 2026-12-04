package rego4k.capabilities

import org.junit.jupiter.api.Assumptions.assumeTrue
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.opa.Opa
import rego4k.opa.Toolchain
import rego4k.opa.capabilities.BundleBuilding
import rego4k.opa.capabilities.Checking
import rego4k.opa.capabilities.Evaluation
import rego4k.opa.capabilities.Formatting
import rego4k.opa.capabilities.Parsing
import rego4k.opa.capabilities.PartialEvaluation
import rego4k.opa.capabilities.Testing
import rego4k.opa.capabilities.WasmBuilding
import rego4k.opa.commandline.cli
import rego4k.opa.embedded.embedded
import rego4k.opa.server.OpaServer
import rego4k.stdlib.stdlib
import rego4k.yaml.yaml
import java.io.File
import rego4k.re2.Re2Engine

/**
 * The engines of the tests, and the list of the engines of each capability. The engines that need the opa binary
 * (in `OPA_BIN` or in `.bench-tools/opa`) do not run without it.
 */
object Engines {
    /** The name of the engine `Toolchain.embedded`, for the differences of a case. */
    const val EMBEDDED = "rego4k embedded"

    /** The name of the engine `OpaServer` against `opa run --server`, for the differences of a case. */
    const val OPA_SERVER = "opa server"

    /** The name of the engine `OpaServer` against rego4k's server, for the differences of a case. */
    const val REGO4K_SERVER = "rego4k server"

    private val binary = File(System.getenv("OPA_BIN") ?: "../../.bench-tools/opa")

    /** The path of the opa binary. Without a binary, the test does not run. */
    private fun opaBinary(): String {
        assumeTrue(binary.canExecute(), "no opa binary")
        return binary.absolutePath
    }

    /** `Opa.cli()`: the reference. */
    private val commandLine = Engine("opa command line") { Opa.cli(opaBinary()) }

    /** `OpaServer` against `opa run --server`, with the command line for [WasmBuilding]. */
    private val opaServer = Engine(OPA_SERVER) { OpaServer(OpaProcess.server(opaBinary())).withWasm(Opa.cli(opaBinary())) }

    /** `OpaServer` against the REST API of rego4k's server, in the process. */
    private val rego4kServer = Engine(REGO4K_SERVER) { Rego4kServer.opaServer(Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.yaml)) }

    /** `Toolchain.embedded`: rego4k in the process, with the pure builtins of OPA and the YAML builtins. */
    private val embedded = Engine(EMBEDDED) { Toolchain.embedded(Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.yaml)) }

    val evaluation: List<Engine<Evaluation>> = listOf(commandLine, opaServer, rego4kServer, embedded)
    val checking: List<Engine<Checking>> = listOf(commandLine, embedded)
    val formatting: List<Engine<Formatting>> = listOf(commandLine, embedded)
    val parsing: List<Engine<Parsing>> = listOf(commandLine, embedded)
    val bundleBuilding: List<Engine<BundleBuilding>> = listOf(commandLine, embedded)
    val wasmBuilding: List<Engine<WasmBuilding>> = listOf(commandLine, opaServer)
    val partialEvaluation: List<Engine<PartialEvaluation>> = listOf(commandLine, opaServer, rego4kServer, embedded)
    val testing: List<Engine<Testing>> = listOf(commandLine, embedded)
}
