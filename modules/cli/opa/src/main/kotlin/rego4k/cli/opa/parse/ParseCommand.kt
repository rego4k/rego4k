package rego4k.cli.opa.parse

import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.cli.Command
import rego4k.cli.Console
import rego4k.cli.flags.CommandLine
import rego4k.cli.flags.Flag
import rego4k.cli.flags.FlagType
import rego4k.cli.flags.Flags
import rego4k.cli.flags.UsageException
import rego4k.cli.opa.outputs.OutputError
import rego4k.opa.OpaException
import rego4k.opa.capabilities.Parsing
import java.nio.file.Files
import java.nio.file.Path

/**
 * `opa parse <path>`: it parses the module at the path with [parsing], and prints its AST. The format `json` is OPA's
 * AST JSON (see [AstJsonText]), and the format `pretty` is the tree of OPA's `ast.Pretty` (see [AstPretty]). As in
 * OPA, the command parses only the first path. The errors go to the error stream as JSON, and the exit code is 1.
 */
class ParseCommand(private val parsing: Parsing) : Command {
    override val name = "parse"
    override val arguments = "<path>"
    override val flags = Flags(
        listOf(Flag("format", 'f', FlagType.Choice(listOf("pretty", "json")))),
        Flags.unsupported("--compatible", "--json-include", "--v0-compatible"),
    )

    override fun run(line: CommandLine, console: Console): Int {
        val path = line.arguments.firstOrNull() ?: throw UsageException("no source file specified")
        val errors = try {
            if (!Files.isRegularFile(Path.of(path))) throw OpaException("open $path: no such file or directory")
            val ast = parsing.parse(RegoFileName(path), RegoFile(Files.readString(Path.of(path))))
            console.out.print(if (line.text("format") == "json") AstJsonText.indented(ast) else AstPretty.text(ast))
            return 0
        } catch (e: OpaException) {
            e.errors.takeIf { it.isNotEmpty() }?.let(OutputError::of) ?: listOf(OutputError.of(e.message.orEmpty()))
        }
        console.err.print(OutputError.json(errors).indented())
        return 1
    }
}
