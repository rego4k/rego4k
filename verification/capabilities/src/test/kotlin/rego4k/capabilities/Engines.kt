package rego4k.capabilities

import org.junit.jupiter.api.Assumptions.assumeTrue
import rego4k.opa.Opa
import rego4k.opa.capabilities.BundleBuilding
import rego4k.opa.capabilities.Checking
import rego4k.opa.capabilities.Evaluation
import rego4k.opa.capabilities.Formatting
import rego4k.opa.capabilities.Parsing
import rego4k.opa.capabilities.PartialEvaluation
import rego4k.opa.capabilities.WasmBuilding
import rego4k.opa.commandline.cli
import java.io.File

/**
 * The engines of the tests, and the list of the engines of each capability. The engines that need the opa binary
 * (in `OPA_BIN` or in `.bench-tools/opa`) do not run without it.
 */
object Engines {
    private val binary = File(System.getenv("OPA_BIN") ?: "../../.bench-tools/opa")

    /** The path of the opa binary. Without a binary, the test does not run. */
    private fun opaBinary(): String {
        assumeTrue(binary.canExecute(), "no opa binary")
        return binary.absolutePath
    }

    /** `Opa.cli()`: the reference. */
    private val commandLine = Engine("opa command line") { Opa.cli(opaBinary()) }

    val evaluation: List<Engine<Evaluation>> = listOf(commandLine)
    val checking: List<Engine<Checking>> = listOf(commandLine)
    val formatting: List<Engine<Formatting>> = listOf(commandLine)
    val parsing: List<Engine<Parsing>> = listOf(commandLine)
    val bundleBuilding: List<Engine<BundleBuilding>> = listOf(commandLine)
    val wasmBuilding: List<Engine<WasmBuilding>> = listOf(commandLine)
    val partialEvaluation: List<Engine<PartialEvaluation>> = listOf(commandLine)
}
