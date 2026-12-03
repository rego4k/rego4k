package rego4k.cli.opa.builds

import rego4k.Rego
import rego4k.RegoFileName
import rego4k.bundles.Bundle
import rego4k.bundles.archives.BundleArchive
import rego4k.bundles.files.Manifest
import rego4k.cli.Command
import rego4k.cli.Console
import rego4k.cli.flags.CommandLine
import rego4k.cli.flags.Flag
import rego4k.cli.flags.FlagType
import rego4k.cli.flags.Flags
import rego4k.cli.flags.UsageException
import rego4k.cli.opa.outputs.OutputError
import rego4k.cli.opa.sources.LoadException
import rego4k.cli.opa.sources.PolicySources
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.opa.OpaException
import rego4k.opa.capabilities.BundleBuilding
import rego4k.values.Obj
import rego4k.values.Str
import java.nio.file.Files
import java.nio.file.Path

/**
 * `opa build <path>...`: it builds a Rego bundle from the policy files of the paths, or from the bundles with `-b`, with
 * [building], and writes it to the file of `-o` (`bundle.tar.gz`). `--revision` sets the revision of the manifest.
 *
 * As in `opa build`, a path of each file in the archive starts with `/`. A module of a bundle has its path in the
 * bundle, and another module has its path as the command line gives it. The errors go to the output, after `error: `,
 * and the exit code is 1.
 *
 * rego4k builds only Rego bundles. `-O` is OPA's optimization by partial evaluation, which rego4k does not have. It is not
 * the tree shaking of rego4k (`Bundle.shake`), so the command rejects it.
 */
class BuildCommand(private val rego: Rego, private val building: BundleBuilding) : Command {
    override val name = "build"
    override val arguments = "<path> [<path> [...]]"
    override val flags = Flags(
        listOf(
            Flag("bundle", 'b', FlagType.Bool),
            Flag("output", 'o', FlagType.Text),
            Flag("revision", 'r', FlagType.Text),
        ),
        Flags.unsupported(
            "--capabilities", "--claims-file", "--compatible", "--debug", "-e, --entrypoint", "--exclude-files-verify", "--follow-symlinks",
            "--format", "--ignore", "-O, --optimize", "--partial-namespace", "--plan-addons", "--prune-unused", "--scope", "--signing-alg",
            "--signing-key", "--signing-plugin", "-t, --target", "--v0-compatible", "--verification-key", "--verification-key-id",
            "--wasm-include-print",
        ),
    )

    override fun run(line: CommandLine, console: Console): Int {
        if (line.arguments.isEmpty()) throw UsageException("expected at least one path")
        val bundles = line.bool("bundle")
        val sources = if (bundles) PolicySources(emptyList(), line.arguments) else PolicySources(line.arguments, emptyList())
        val error = try {
            val built = building.build(sources.load(rego)).let { built -> line.text("revision")?.let { revised(built, it) } ?: built }
            val modules = if (bundles) built.modules.mapKeys { (name, _) -> RegoFileName(inBundle(name.value, line.arguments)) } else built.modules
            val files = built.copy(modules = modules).files().map { (path, bytes) -> "/$path" to bytes }
            Files.newOutputStream(Path.of(line.text("output") ?: "bundle.tar.gz")).use { BundleArchive.write(files, it) }
            return 0
        } catch (e: LoadException) {
            "load error: ${e.text}"
        } catch (e: OpaException) {
            if (e.errors.isEmpty()) e.message else OutputError.text(OutputError.of(e.errors))
        }
        console.out.println("error: $error")
        return 1
    }

    /** The [bundle] with the [revision] in its manifest. */
    private fun revised(bundle: Bundle, revision: String): Bundle {
        val manifest = JsonReader.parse(bundle.manifest!!.text) as Obj
        return bundle.copy(manifest = Manifest(JsonWriter.write(manifest.with(Str("revision"), Str(revision))).toString()))
    }

    /** The path of the module [name] in its bundle: without the path of the bundle directory that starts it. */
    private fun inBundle(name: String, bundles: List<String>): String =
        bundles.map { it.trimEnd('/') + "/" }.firstOrNull(name::startsWith)?.let(name::removePrefix) ?: name
}
