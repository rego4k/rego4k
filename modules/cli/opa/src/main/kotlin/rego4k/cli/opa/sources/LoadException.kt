package rego4k.cli.opa.sources

import rego4k.cli.opa.outputs.OutputError
import rego4k.errors.RegoException

/**
 * An error of the load of the policy files (see [PolicySources]). [errors] are the errors in OPA's JSON, and [text] is
 * the text that `opa check` and `opa build` print. `opa eval` prints other texts.
 */
sealed class LoadException(message: String) : RuntimeException(message) {
    abstract val errors: List<OutputError>
    abstract val text: String

    /** The [path] does not exist. [bundle] is true for a path of `-b`. The message is the message of Go's `os.Stat`. */
    class Missing(val path: String, val bundle: Boolean) : LoadException("stat $path: no such file or directory") {
        override val errors get() = listOf(OutputError.of(if (bundle) text else message.orEmpty()))
        override val text get() = if (bundle) "error reading \"$path\": $message" else "1 error occurred during loading: $message"
    }

    /** A module does not parse: the [error] has the errors. [bundle] is the path of `-b`, or null for a file. */
    class Parse(val bundle: String?, val error: RegoException) : LoadException(error.report) {
        override val errors get() = OutputError.of(error.errors)
        override val text get() = OutputError.text(errors).let { if (bundle != null) "bundle $bundle: $it" else it.replaceFirst(" occurred", " occurred during loading") }
    }

    /** The bundle at [bundle] has an error, for example a manifest that is not valid. */
    class Unreadable(val bundle: String, message: String) : LoadException(message) {
        override val errors get() = listOf(OutputError.of(text))
        override val text get() = "bundle $bundle: $message"
    }
}
