package rego4k.cli.opa.fmt

import org.bitbucket.cowwoc.diffmatchpatch.DiffMatchPatch
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.cli.Command
import rego4k.cli.Console
import rego4k.cli.flags.CommandLine
import rego4k.cli.flags.Flag
import rego4k.cli.flags.FlagType
import rego4k.cli.flags.Flags
import rego4k.opa.OpaException
import rego4k.opa.capabilities.Formatting
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name

/**
 * `opa fmt [path...]`: it formats each `.rego` file of the paths with [formatting], and prints the result. With no
 * path, it formats the module of the input stream. The flags change the output:
 * - `-w`: it writes each changed file, and prints nothing.
 * - `-l`: it prints the path of each file that would change.
 * - `-d`: it prints the difference of each changed file, as OPA's library go-diff colours it.
 * - `--fail`: a file that would change is an error, `unexpected diff`, with the exit code 2.
 *
 * A file that does not parse stops the command, with the exit code 2. A path that does not exist gives the exit code 1.
 */
class FmtCommand(private val formatting: Formatting) : Command {
    override val name = "fmt"
    override val arguments = "[path [...]]"
    override val flags = Flags(
        listOf(Flag("write", 'w', FlagType.Bool), Flag("list", 'l', FlagType.Bool), Flag("diff", 'd', FlagType.Bool), Flag("fail", null, FlagType.Bool)),
        Flags.unsupported("--capabilities", "--check-result", "--compatible", "--drop-v0-imports", "--v0-compatible", "--v0-v1"),
    )

    override fun run(line: CommandLine, console: Console): Int {
        if (line.arguments.isEmpty()) return formatInput(console)
        for (path in line.arguments) {
            if (!Files.exists(Path.of(path))) {
                console.err.println("lstat $path: no such file or directory")
                return 1
            }
            for (file in regoFiles(Path.of(path))) {
                val error = format(file, line, console)
                if (error != null) {
                    console.err.println(error)
                    return 2
                }
            }
        }
        return 0
    }

    /** Formats the module of the input stream, with the name `stdin`. A parse error gives the exit code 1. */
    private fun formatInput(console: Console): Int = try {
        console.out.print(formatting.format(RegoFileName("stdin"), RegoFile(console.input.readAllBytes().toString(Charsets.UTF_8))))
        0
    } catch (e: OpaException) {
        console.err.println(e.message)
        1
    }

    /** Formats the [file] as the flags of [line] say, and gives the error, or null. */
    private fun format(file: Path, line: CommandLine, console: Console): String? {
        val contents = Files.readString(file)
        val formatted = try {
            formatting.format(RegoFileName(file.toString()), RegoFile(contents))
        } catch (e: OpaException) {
            return "failed to format Rego source file: ${e.message}"
        }
        val changed = contents != formatted
        val fail = line.bool("fail")
        when {
            line.bool("list") -> if (changed) console.out.println(file)
            line.bool("diff") -> if (changed) console.out.println(diff(contents, formatted))
            changed && fail -> return UNEXPECTED_DIFF
            line.bool("write") -> if (changed) Files.writeString(file, formatted)
            else -> console.out.print(formatted)
        }
        return UNEXPECTED_DIFF.takeIf { changed && fail }
    }

    /** The `.rego` files of [path], in the order of Go's `filepath.Walk`: the entries of each directory in the order of their names. */
    private fun regoFiles(path: Path): List<Path> = when {
        path.isDirectory() -> path.listDirectoryEntries().sortedBy { it.name }.flatMap(::regoFiles)
        path.extension == "rego" -> listOf(path)
        else -> emptyList()
    }

    /**
     * The difference of [old] and [new], as go-diff's `DiffPrettyText` gives it: each line of a deletion in red, and each
     * line of an insertion in green.
     */
    private fun diff(old: String, new: String): String = DiffMatchPatch().diffMain(old, new, false).joinToString("") { diff ->
        when (diff.operation!!) {
            DiffMatchPatch.Operation.INSERT -> coloured(diff.text, GREEN)
            DiffMatchPatch.Operation.DELETE -> coloured(diff.text, RED)
            DiffMatchPatch.Operation.EQUAL -> diff.text
        }
    }

    private fun coloured(text: String, colour: String) = text.split("\n").joinToString("$RESET\n", postfix = RESET) { colour + it }

    private companion object {
        const val UNEXPECTED_DIFF = "unexpected diff"
        const val GREEN = "\u001b[32m"
        const val RED = "\u001b[31m"
        const val RESET = "\u001b[0m"
    }
}
