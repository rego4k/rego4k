package rego4k.examples.server

import org.http4k.core.Filter
import org.http4k.core.Response
import org.http4k.core.Status.Companion.UNAUTHORIZED
import org.http4k.core.with
import rego4k.server.signing.SignedDecisions
import rego4k.signing.verifier.Principal

/** The token of a client, as the application checks it, for example the claims of a JWT. */
class Token(val issuer: String, val subject: String)

/** The authentication filter of the application. It finds the bearer token of each request in [tokens]. */
fun authentication(tokens: Map<String, Token>): Filter {
    // example server-authentication
    val authentication = Filter { next ->
        { request ->
            // your own check
            val token = request.header("Authorization")
                ?.removePrefix("Bearer ")
                ?.let(tokens::get)
            if (token == null) Response(UNAUTHORIZED)
            else next(
                request.with(
                    SignedDecisions.principal of Principal(token.issuer, token.subject)
                )
            )
        }
    }
    // example end
    return authentication
}
