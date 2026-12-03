package rego4k.cli.shaking

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.bundles.shaking.WasmModules
import rego4k.bundles.shaking.dryruns.shakeDryRun
import rego4k.bundles.shaking.shake
import rego4k.cli.Command
import rego4k.cli.Console
import rego4k.cli.flags.CommandLine
import rego4k.cli.flags.Flag
import rego4k.cli.flags.FlagType
import rego4k.cli.flags.Flags
import rego4k.cli.flags.UsageException
import rego4k.opa.Opa
import rego4k.opa.commandline.cli
import rego4k.opa.rebuiltBy
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import kotlin.io.path.outputStream

/**
 * `rego4k shake <bundle>`: it reads the bundle (a directory or a `.tar.gz` file), keeps only the rules and the data that
 * the entrypoints of `-e` can reach (see `Bundle.shake`), and writes the shaken bundle to the file of `-o`
 * (`shaken.tar.gz`). The command has the engine [rego], which parses and compiles the bundle.
 * - `--wasm`: the command gives the shaken bundle to `opa build -t wasm` with the entrypoints (`Opa.cli`), and writes the
 *   shaken bundle with the wasm modules that OPA built (`WasmModules.rebuiltBy`). `--opa` is the path of the `opa`
 *   binary, and the default finds `opa` on the `PATH`.
 * - `--dry-run`: the command writes no bundle. It prints the dry run (see `Bundle.shakeDryRun`): the kept, deleted and
 *   added lines of each file, the counts, and the builtins that the shaken bundle needs. `-f json` prints it as JSON.
 *
 * `opa build` has no tree shaking: its `-O` is an optimization by partial evaluation. Thus tree shaking is a command
 * of rego4k, and not a flag of `build`, which has only OPA's flags.
 *
 * If an entrypoint has no rules and no data, or if `opa` cannot build the bundle, the command prints `error: <reason>`
 * and gives 1.
 */
class ShakeCommand(private val rego: Rego) : Command {
    override val name = "shake"
    override val arguments = "<bundle>"
    override val flags = Flags(
        listOf(
            Flag("entrypoint", 'e', FlagType.Text),
            Flag("output", 'o', FlagType.Text),
            Flag("wasm", null, FlagType.Bool),
            Flag("opa", null, FlagType.Text),
            Flag("dry-run", null, FlagType.Bool),
            Flag("format", 'f', FlagType.Choice(listOf("pretty", "json"))),
        ),
        emptyList(),
    )

    override fun run(line: CommandLine, console: Console): Int {
        val path = line.arguments.singleOrNull() ?: throw UsageException("expected one bundle")
        val entrypoints = line.texts("entrypoint").ifEmpty { throw UsageException("give at least one entrypoint with -e") }
        val dryRun = line.bool("dry-run")
        if (!dryRun && line.text("format") != null) throw UsageException("--format needs --dry-run")
        if (dryRun && (line.bool("wasm") || line.text("output") != null)) throw UsageException("--dry-run writes no bundle, so it cannot occur with --wasm or --output")
        if (!line.bool("wasm") && line.text("opa") != null) throw UsageException("--opa needs --wasm")
        try {
            val bundle = Bundle.read(Path.of(path))
            if (dryRun) {
                val shaken = bundle.shakeDryRun(rego, *entrypoints.toTypedArray())
                console.out.print(if (line.text("format") == "json") DryRunOutput.json(entrypoints, shaken) else DryRunOutput.pretty(shaken))
                return 0
            }
            val shaken = bundle.shake(rego, *entrypoints.toTypedArray()).bundle
            val written = if (line.bool("wasm")) WasmModules.rebuiltBy(Opa.cli(line.text("opa") ?: "opa")).addTo(shaken, entrypoints) else shaken
            Path.of(line.text("output") ?: "shaken.tar.gz").outputStream().use(written::write)
            return 0
        } catch (e: NoSuchFileException) {
            console.err.println("error: no such file: ${e.message}")
        } catch (e: Exception) {
            console.err.println("error: ${e.message}")
        }
        return 1
    }
}
