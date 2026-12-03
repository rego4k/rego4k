package rego4k.cli.decisionsigning

import rego4k.bundles.Bundle
import rego4k.cli.Console
import rego4k.cli.flags.CommandLine
import rego4k.cli.flags.Flag
import rego4k.cli.flags.FlagType
import rego4k.cli.flags.UsageException
import rego4k.encodings.JsonReader
import rego4k.values.Value
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.io.path.writeText

// The files that the commands of this module read and write, and their errors.

/** `-b`: the bundle of the policy, a directory or a `.tar.gz` file. */
internal val BUNDLE = Flag("bundle", 'b', FlagType.Text)

/** `-i`: the JSON file of the input. */
internal val INPUT = Flag("input", 'i', FlagType.Text)

/** `-o`: the file of the output. Without it, the command prints the output. */
internal val OUTPUT = Flag("output", 'o', FlagType.Text)

/** The bundle of `-b`. If [line] has no `-b`, this function throws a [UsageException]. */
internal fun bundle(line: CommandLine): Bundle = Bundle.read(Path.of(line.text(BUNDLE.name) ?: throw UsageException("give the bundle with -b")))

/** The input of `-i`. If [line] has no `-i`, this function throws a [UsageException]. */
internal fun input(line: CommandLine): Value = JsonReader.parse(Path.of(line.text(INPUT.name) ?: throw UsageException("give the input with -i")).readText())

/** The single argument of [line], the [name] in the usage. If [line] has no argument or more than one, this function throws a [UsageException]. */
internal fun argument(line: CommandLine, name: String): String = line.arguments.singleOrNull() ?: throw UsageException("expected one argument: $name")

/**
 * Runs [command], and writes the text that it gives to the file of `-o`, or prints it. If a file cannot be read, or a
 * bundle, a key, an input or an envelope is not valid, it prints `error: <message>` and gives 1. An error of the command
 * line goes to `Cli`, which prints the usage.
 */
internal fun output(line: CommandLine, console: Console, command: () -> String): Int {
    val text = try {
        command()
    } catch (e: UsageException) {
        throw e
    } catch (e: NoSuchFileException) {
        return failed(console, "no such file: ${e.message}")
    } catch (e: Exception) {
        return failed(console, e.message ?: e.toString())
    }
    val output = line.text(OUTPUT.name)
    if (output == null) console.out.println(text) else Path.of(output).writeText(text + "\n")
    return 0
}

private fun failed(console: Console, message: String): Int {
    console.err.println("error: $message")
    return 1
}
