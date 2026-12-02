package rego4k.server.api

import org.http4k.core.Status
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.INTERNAL_SERVER_ERROR
import rego4k.errors.RegoException

/**
 * An error of OPA's REST API: the HTTP [status], the [code] and the [message], and the [errors] of Rego that caused it.
 * The response body is `{"code": ..., "message": ..., "errors": [...]}`.
 */
internal class ApiError(val status: Status, val code: String, override val message: String, val errors: List<RegoException> = emptyList()) :
    RuntimeException(message) {

    companion object {
        /** The code of an error in the request. */
        const val INVALID_PARAMETER = "invalid_parameter"

        /** The code of an error in the server, for example in the evaluation of a query. */
        const val INTERNAL = "internal_error"

        /**
         * The error of OPA's REST API for the errors of Rego in [e]. A parse error or a compile error is an error in the
         * request (400). An error of the evaluation is an error in the server (500).
         */
        fun of(e: RegoException): ApiError = when {
            e.code == RegoException.PARSE -> ApiError(BAD_REQUEST, INVALID_PARAMETER, "error(s) occurred while parsing query", e.errors)
            e.code.startsWith("rego_") -> ApiError(BAD_REQUEST, INVALID_PARAMETER, "error(s) occurred while compiling query", e.errors)
            else -> ApiError(INTERNAL_SERVER_ERROR, INTERNAL, "error(s) occurred while evaluating query", e.errors)
        }
    }
}
