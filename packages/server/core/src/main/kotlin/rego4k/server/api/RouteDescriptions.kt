package rego4k.server.api

import org.http4k.contract.RouteMetaDsl
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.INTERNAL_SERVER_ERROR
import rego4k.ast.sources.Location
import rego4k.errors.RegoException
import rego4k.server.api.errors.ApiError
import rego4k.server.api.errors.ErrorBody
import rego4k.server.api.errors.errorBody
import rego4k.values.*

// The descriptions of the routes in the OpenAPI description, with an example of each body.

/** The body of a request of the Data API, with an example. */
fun RouteMetaDsl.receivingDataRequest() {
    receiving(dataRequest to EXAMPLE_INPUT)
}

/** The errors of OPA's REST API: an error in the request, and an error in the server. */
fun RouteMetaDsl.describeErrors() {
    returning(BAD_REQUEST, errorBody to ErrorBody.of(ApiError.of(RegoException.parse(Location("", 1, 6), "unexpected eof token"))))
    returning(
        INTERNAL_SERVER_ERROR,
        errorBody to ErrorBody.of(ApiError.of(RegoException(RegoException.CONFLICT, "complete rules must not produce multiple outputs", Location("authz/policy.rego", 7, 1)))),
    )
}

private val EXAMPLE_INPUT = DataRequest(Obj.of("user" to Str("alice")))
