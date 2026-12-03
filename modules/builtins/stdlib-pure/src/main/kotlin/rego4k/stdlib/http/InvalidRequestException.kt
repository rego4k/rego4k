package rego4k.stdlib.http

import rego4k.ast.sources.Location
import rego4k.errors.RegoException

/**
 * A method or a URL of a request of `http.send` that Go's `http.NewRequest` rejects. The [message] is Go's message.
 * OPA gives it as an error of the builtin, at the location of the call.
 */
class InvalidRequestException(override val message: String) : Exception(message) {
    /**
     * OPA's message of the error of the builtin at [location], for example
     * `policy.rego:3: eval_builtin_error: http.send: net/http: invalid method "A B"`. With `raise_error: false`, the
     * result of `http.send` has this message.
     */
    fun locatedMessage(location: Location?): String = RegoException(RegoException.BUILTIN, "http.send: $message", location).fullMessage
}
