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
import rego4k.opa.capabilities.WasmBuilding
import rego4k.opa.commandline.cli
import rego4k.opa.embedded.embedded
import rego4k.stdlib.stdlib
import rego4k.yaml.yaml
import java.io.File

/**
 * The engines of the tests, and the list of the engines of each capability. The engines that need the opa binary
 * (in `OPA_BIN` or in `.bench-tools/opa`) do not run without it.
 */
object Engines {
    /** The name of the engine `Toolchain.embedded`, for the differences of a case. */
    const val EMBEDDED = "rego4k embedded"

    private val binary = File(System.getenv("OPA_BIN") ?: "../../.bench-tools/opa")

    /** The path of the opa binary. Without a binary, the test does not run. */
    private fun opaBinary(): String {
        assumeTrue(binary.canExecute(), "no opa binary")
        return binary.absolutePath
    }

    /** `Opa.cli()`: the reference. */
    private val commandLine = Engine("opa command line") { Opa.cli(opaBinary()) }

    /** `Toolchain.embedded`: rego4k in the process, with the pure builtins of OPA and the YAML builtins. */
    private val embedded = Engine(EMBEDDED) { Toolchain.embedded(Rego(Builtins.stdlib + Builtins.yaml)) }

    val evaluation: List<Engine<Evaluation>> = listOf(commandLine, embedded)
    val checking: List<Engine<Checking>> = listOf(commandLine, embedded)
    val formatting: List<Engine<Formatting>> = listOf(commandLine, embedded)
    val parsing: List<Engine<Parsing>> = listOf(commandLine, embedded)
    val bundleBuilding: List<Engine<BundleBuilding>> = listOf(commandLine, embedded)
    val wasmBuilding: List<Engine<WasmBuilding>> = listOf(commandLine)
    val partialEvaluation: List<Engine<PartialEvaluation>> = listOf(commandLine)
}
