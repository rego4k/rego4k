package rego4k.cli.flags

/**
 * A flag of a command, as OPA declares it with pflag: a long [name], for example `format`, an optional one-letter
 * [shorthand], for example `f`, and the [type] of its value. The usage shows the [help] after the flag. A flag whose
 * name starts with `dangerously` has a help that says what can go wrong, and when the flag is safe.
 */
class Flag @JvmOverloads constructor(val name: String, val shorthand: Char?, val type: FlagType, val help: String? = null) {
    /** The name of the flag in pflag's messages: `-f, --format`, or `--fail` if it has no shorthand. */
    val display: String get() = (shorthand?.let { "-$it, " } ?: "") + "--$name"
}

/** The type of the value of a [Flag]. */
sealed interface FlagType {
    /** A flag with no value, such as `--fail`. It can also have the form `--fail=false`. */
    data object Bool : FlagType

    /** A flag with a text value. If the command line gives the flag more than one time, each value counts, for example `-d a -d b`. */
    data object Text : FlagType

    /** A flag with an integer value, such as `-p 4`. */
    data object Int : FlagType

    /** A flag whose value must be one of the [values], for example `--format json`. */
    class Choice(val values: List<String>) : FlagType
}
