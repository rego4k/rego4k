package rego4k.server.api.errors

import com.ubertob.kondor.json.JAny
import com.ubertob.kondor.json.JsonStyle
import com.ubertob.kondor.json.array
import com.ubertob.kondor.json.jsonnode.JsonNodeObject
import com.ubertob.kondor.json.num
import com.ubertob.kondor.json.obj
import com.ubertob.kondor.json.str
import org.http4k.format.autoBody

/**
 * The body of an error of OPA's REST API: `{"code": ..., "message": ..., "errors": [...]}`. The [errors] are the errors
 * of Rego that caused it. The body has no `errors` if there are none.
 */
internal data class ErrorBody(val code: String, val message: String, val errors: List<RegoError>?) {
    companion object {
        /** The body of [error]. */
        fun of(error: ApiError) = ErrorBody(
            error.code,
            error.message,
            error.errors.map { e -> RegoError(e.code, e.message, e.location?.let { ErrorLocation(it.file, it.row, it.col) }) }.ifEmpty { null },
        )
    }
}

/** An error of Rego in an [ErrorBody]: its code, its message and its location, if it has one. */
internal data class RegoError(val code: String, val message: String, val location: ErrorLocation?)

/** The location of a [RegoError]: the file, and the row and the column from 1. */
internal data class ErrorLocation(val file: String, val row: Int, val col: Int)

/** The Kondor converter of an [ErrorBody]. */
private object JErrorBody : JAny<ErrorBody>() {
    private val code by str(ErrorBody::code)
    private val message by str(ErrorBody::message)
    private val errors by array(JRegoError, ErrorBody::errors)

    override fun JsonNodeObject.deserializeOrThrow() = ErrorBody(+code, +message, +errors)
}

private object JRegoError : JAny<RegoError>() {
    private val code by str(RegoError::code)
    private val message by str(RegoError::message)
    private val location by obj(JErrorLocation, RegoError::location)

    override fun JsonNodeObject.deserializeOrThrow() = RegoError(+code, +message, +location)
}

private object JErrorLocation : JAny<ErrorLocation>() {
    private val file by str(ErrorLocation::file)
    private val row by num(ErrorLocation::row)
    private val col by num(ErrorLocation::col)

    override fun JsonNodeObject.deserializeOrThrow() = ErrorLocation(+file, +row, +col)
}

/** The body of an error, as OPA writes it: `{"code": ..., "message": ..., "errors": [...]}`. */
internal val errorBody = JErrorBody.autoBody("An error of OPA's REST API", renderStyle = JsonStyle.compact).toLens()
