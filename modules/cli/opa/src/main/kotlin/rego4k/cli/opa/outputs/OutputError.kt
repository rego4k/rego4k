package rego4k.cli.opa.outputs

import java.util.Base64
import rego4k.ast.sources.Location
import rego4k.errors.ParserErrorDetail
import rego4k.errors.RegoException
import rego4k.values.Num
import rego4k.values.Str

/**
 * An error in the output of a command, as OPA's `presentation.OutputError`: the [message], the [code], the [location]
 * and the [detail] of a parse error. [text] is the text of the error, as OPA prints it.
 *
 * rego4k gives no details for the other errors, for example the types of a type error, and no stack trace of an
 * error of an evaluation. OPA's JSON has them.
 */
class OutputError private constructor(
    private val message: String,
    private val code: String,
    private val location: Location?,
    private val detail: ParserErrorDetail?,
    val text: String,
) {
    /**
     * The members of the error in OPA's JSON, in the order of the fields of `OutputError`. If [locationText] is true, the
     * location has its text in base64, as with `opa parse --json-include locations`.
     */
    @JvmOverloads fun json(locationText: Boolean = false): JsonStruct = JsonStruct(
        listOfNotNull(
            "message" to Str(message),
            code.takeIf { it.isNotEmpty() }?.let { "code" to Str(it) },
            location?.let { "location" to JsonStruct(listOfNotNull("file" to Str(it.file), "row" to Num(it.row), "col" to Num(it.col), it.text.takeIf { t -> locationText && t.isNotEmpty() }?.let { t -> "text" to Str(Base64.getEncoder().encodeToString(t.toString().toByteArray(Charsets.UTF_8))) })) },
            detail?.let { "details" to JsonStruct(listOf("line" to Str(it.line), "idx" to Num(it.idx))) },
        ),
    )

    companion object {
        /**
         * The [errors], for example the `errors` of a [RegoException]. An error without a code is an error of a bundle:
         * it has only its message.
         */
        fun of(errors: List<RegoException>): List<OutputError> = errors.map { error ->
            if (error.code.isEmpty()) of(error.message) else OutputError(error.message, error.code, error.location, error.parserDetail, error.fullMessage)
        }

        /** An error that has only a [message], for example an error of OPA's loader. */
        fun of(message: String): OutputError = OutputError(message, "", null, null, message)

        /** The text of [errors], as Go's `OutputErrors.Error` writes it: `1 error occurred: ...`, or `2 errors occurred:` and one error on each line. */
        fun text(errors: List<OutputError>): String =
            if (errors.size == 1) "1 error occurred: ${errors.single().text}" else "${errors.size} errors occurred:\n" + errors.joinToString("\n") { it.text }

        /** The JSON of [errors], as OPA writes it: an object with the member `errors`. For [locationText], see [OutputError.json]. */
        @JvmOverloads
        fun json(errors: List<OutputError>, locationText: Boolean = false): JsonStruct = JsonStruct(listOf("errors" to errors.map { it.json(locationText) }))
    }
}
