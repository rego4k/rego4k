package rego4k.server.api.errors

import org.http4k.contract.ErrorResponseRenderer
import org.http4k.core.Filter
import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.INTERNAL_SERVER_ERROR
import org.http4k.core.with
import org.http4k.lens.LensFailure
import rego4k.signing.verifier.bundles.BundleName
import rego4k.errors.RegoException
import rego4k.optins.Rego4kVolatile

/**
 * An error of OPA's REST API: the HTTP [status], the [code] and the [message], and the [errors] of Rego that caused it.
 * The response body is `{"code": ..., "message": ..., "errors": [...]}`.
 */
class ApiError @JvmOverloads constructor(val status: Status, val code: String, override val message: String, val errors: List<RegoException> = emptyList()) :
    RuntimeException(message) {

    companion object {
        /** The code of an error in the request. */
        const val INVALID_PARAMETER = "invalid_parameter"

        /** The code of an error for a resource that the server does not have, for example a bundle. */
        const val NOT_FOUND = "resource_not_found"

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

        /** The error for a request to a bundle with the [name] that the server does not have (404). */
        fun noBundle(name: BundleName): ApiError = ApiError(Status.NOT_FOUND, NOT_FOUND, "the server has no bundle $name")
    }
}

/**
 * The responses of the errors of the server, as OPA gives them. The body of each error is an [ErrorBody].
 * - The contract calls [badRequest] if a lens cannot read a request. A body lens throws OPA's [ApiError] (see
 *   `RequestBodies`). Thus the response has OPA's status, code and message, not the error of the contract.
 * - [filter] gives the response of an [ApiError] or a [RegoException] that a route throws.
 */
@Rego4kVolatile object ApiErrors : ErrorResponseRenderer {
    override fun badRequest(lensFailure: LensFailure): Response =
        response(lensFailure.cause as? ApiError ?: ApiError(BAD_REQUEST, ApiError.INVALID_PARAMETER, lensFailure.message.orEmpty()))

    /** The filter that gives the response of an error of a route. */
    val filter = Filter { next ->
        { request ->
            try {
                next(request)
            } catch (e: ApiError) {
                response(e)
            } catch (e: RegoException) {
                response(ApiError.of(e))
            }
        }
    }

    /** The response of [error]. */
    private fun response(error: ApiError): Response = Response(error.status).with(errorBody of ErrorBody.of(error))
}
