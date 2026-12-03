package rego4k.testing.commandline

import java.nio.file.Path

/**
 * The options of `opa test` that `rego4k-test` knows, from its command line:
 * `[-v] [-b] [--run <regex>] [-z] [--strict-builtin-errors] [--fail-on-empty] <path>...`.
 * A flag can also have the form `--name=value` or `-r=value`. Another flag is an error ([IllegalArgumentException]).
 */
data class TestOptions(
    val paths: List<Path>,
    /** `-v`, `--verbose`: show each test, and the trace of each failure. */
    val verbose: Boolean = false,
    /** `-b`, `--bundle`: the path is a bundle, a directory or a `.tar.gz` file. rego4k-test reads one bundle only. */
    val bundle: Boolean = false,
    /** `-r`, `--run`: run only the tests whose full names the regex finds. */
    val run: Regex? = null,
    /** `-z`, `--exit-zero-on-skipped`: a skipped test does not change the exit code. */
    val exitZeroOnSkipped: Boolean = false,
    /** `--strict-builtin-errors`: an error of a builtin stops the test, with the outcome `ERROR`. */
    val strictBuiltinErrors: Boolean = false,
    /** `--fail-on-empty`: if no test runs, the exit code is 1. */
    val failOnEmpty: Boolean = false,
) {
    companion object {
        const val USAGE = "Usage: rego4k-test [-v] [-b] [--run <regex>] [-z] [--strict-builtin-errors] [--fail-on-empty] <path> [path...]"

        fun parse(args: List<String>): TestOptions {
            var options = TestOptions(emptyList())
            val rest = args.iterator()
            for (arg in rest) {
                val name = arg.substringBefore('=')
                fun flag(): Boolean = if (name == arg) true else arg.substringAfter('=').toBooleanStrictOrNull()
                    ?: throw IllegalArgumentException("invalid value for $name: $arg")
                options = when {
                    !arg.startsWith("-") -> options.copy(paths = options.paths + listOf(Path.of(arg))) // a Path is an Iterable of its parts
                    name == "-v" || name == "--verbose" -> options.copy(verbose = flag())
                    name == "-b" || name == "--bundle" -> options.copy(bundle = flag())
                    name == "-z" || name == "--exit-zero-on-skipped" -> options.copy(exitZeroOnSkipped = flag())
                    name == "--strict-builtin-errors" -> options.copy(strictBuiltinErrors = flag())
                    name == "--fail-on-empty" -> options.copy(failOnEmpty = flag())
                    name == "-r" || name == "--run" -> {
                        val regex = if (name != arg) arg.substringAfter('=') else if (rest.hasNext()) rest.next() else throw IllegalArgumentException("$name needs a regex")
                        options.copy(run = Regex(regex))
                    }
                    else -> throw IllegalArgumentException("unknown flag: $arg")
                }
            }
            if (options.paths.isEmpty()) throw IllegalArgumentException("specify at least one file")
            if (options.bundle && options.paths.size > 1) throw IllegalArgumentException("--bundle needs one path")
            return options
        }
    }
}
