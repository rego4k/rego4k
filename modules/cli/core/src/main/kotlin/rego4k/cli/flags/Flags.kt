package rego4k.cli.flags

/**
 * The flags of one command: the flags of OPA that rego4k [supported], and the flags of OPA that rego4k does not
 * support. Each command also has `-h` and `--help`.
 *
 * [parse] reads a command line as OPA's library pflag reads it, with pflag's messages for its errors. A flag that is
 * [unsupported] is an error with the message `not supported by rego4k: --<name>`. Thus a command line that needs a
 * capability that rego4k does not have fails, and does not give another result.
 */
class Flags(private val supported: List<Flag>, private val unsupported: List<Flag>) {
    private val all = supported + HELP

    /**
     * The flags and the arguments of [args]. The forms of a flag are the forms of pflag: `--name value`, `--name=value`,
     * `-n value`, `-nvalue`, `-n=value`, and bool flags together, such as `-vb`. `--` ends the flags.
     * An error of the command line throws a [UsageException].
     */
    fun parse(args: List<String>): CommandLine {
        val values = LinkedHashMap<String, MutableList<String>>()
        val arguments = ArrayList<String>()
        val rest = args.iterator()
        fun set(flag: Flag, value: String) {
            values.getOrPut(flag.name, ::ArrayList) += checked(flag, value)
        }
        while (rest.hasNext()) {
            val arg = rest.next()
            when {
                arg == "--" -> rest.forEachRemaining(arguments::add)
                arg.startsWith("--") -> {
                    val name = arg.substring(2).substringBefore('=')
                    val flag = long(name)
                    when {
                        arg.contains('=') -> set(flag, arg.substringAfter('='))
                        flag.type == FlagType.Bool -> set(flag, "true")
                        rest.hasNext() -> set(flag, rest.next())
                        else -> throw UsageException("flag needs an argument: $arg")
                    }
                }
                arg.startsWith("-") && arg.length > 1 -> {
                    // Each bool shorthand takes no value, so the next letter is another flag. Another flag takes the rest as its value.
                    val shorthands = arg.substring(1)
                    var i = 0
                    while (i < shorthands.length) {
                        val flag = short(shorthands[i], shorthands)
                        val after = shorthands.substring(i + 1)
                        if (flag.type == FlagType.Bool && !after.startsWith("=")) {
                            set(flag, "true")
                            i++
                            continue
                        }
                        when {
                            after.startsWith("=") -> set(flag, after.substring(1))
                            after.isNotEmpty() -> set(flag, after)
                            rest.hasNext() -> set(flag, rest.next())
                            else -> throw UsageException("flag needs an argument: '${flag.shorthand}' in -$shorthands")
                        }
                        break
                    }
                }
                else -> arguments += arg
            }
        }
        return CommandLine(arguments, values)
    }

    /** The flags of a usage text, one on each line. The help of a flag is on the line below it. */
    fun usage(): String = all.joinToString("\n") { flag ->
        val value = when (val type = flag.type) {
            FlagType.Bool -> ""
            FlagType.Text -> " string"
            FlagType.Int -> " int"
            is FlagType.Choice -> type.values.joinToString(",", " {", "}")
        }
        "  ${if (flag.shorthand != null) "-${flag.shorthand}, " else "    "}--${flag.name}$value${flag.help?.let { "\n            $it" }.orEmpty()}"
    }

    private fun long(name: String): Flag = all.find { it.name == name } ?: unsupported(unsupported.find { it.name == name })
        ?: throw UsageException("unknown flag: --$name")

    private fun short(c: Char, shorthands: String): Flag = all.find { it.shorthand == c } ?: unsupported(unsupported.find { it.shorthand == c })
        ?: throw UsageException("unknown shorthand flag: '$c' in -$shorthands")

    private fun unsupported(flag: Flag?): Flag? = flag?.let { throw UsageException("not supported by rego4k: --${it.name}") }

    /** The [value] of [flag], checked as pflag checks it. A bool value has one of the forms of Go's `strconv.ParseBool`. */
    private fun checked(flag: Flag, value: String): String = when (val type = flag.type) {
        FlagType.Bool -> when (value) {
            "1", "t", "T", "TRUE", "true", "True" -> "true"
            "0", "f", "F", "FALSE", "false", "False" -> "false"
            else -> throw UsageException("invalid argument \"$value\" for \"${flag.display}\" flag: must be true or false")
        }
        FlagType.Text -> value
        FlagType.Int -> value.toIntOrNull()?.toString()
            ?: throw UsageException("invalid argument \"$value\" for \"${flag.display}\" flag: must be an integer")
        is FlagType.Choice -> value.takeIf { it in type.values }
            ?: throw UsageException("invalid argument \"$value\" for \"${flag.display}\" flag: must be one of ${type.values.joinToString(",", "{", "}")}")
    }

    companion object {
        private val HELP = Flag("help", 'h', FlagType.Bool)

        /**
         * The flags of OPA that rego4k does not support, with their names in the form of OPA's help: `--capabilities`,
         * or `-e, --entrypoint` for a flag with a shorthand. [parse] rejects them, so their type has no effect.
         */
        fun unsupported(vararg names: String): List<Flag> =
            names.map { name -> Flag(name.substringAfter("--"), name.takeIf { !it.startsWith("--") }?.get(1), FlagType.Bool) }
    }
}

/** The [arguments] of a command line, and the [values] of its flags by their long names, in the order of the command line. */
class CommandLine(val arguments: List<String>, private val values: Map<String, List<String>>) {
    /** The value of a bool flag. The last value counts. */
    fun bool(name: String): Boolean = values[name]?.last() == "true"

    /** The value of a flag with one value, or null if the command line does not give it. The last value counts. */
    fun text(name: String): String? = values[name]?.last()

    /** The value of an integer flag, or null if the command line does not give it. The last value counts. */
    fun int(name: String): Int? = values[name]?.last()?.toInt()

    /** Each value of a flag that the command line can give more than one time, such as `-d`. */
    fun texts(name: String): List<String> = values[name].orEmpty()
}

/** An error of a command line, for example an unknown flag. The command prints `Error: <message>` and its usage, and exits with 1. */
class UsageException(message: String) : RuntimeException(message)
