package rego4k.examples.builtins

import org.http4k.client.JavaHttpClient
import org.http4k.core.Method.GET
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.core.then
import org.http4k.filter.ClientFilters
import org.http4k.routing.bind
import org.http4k.routing.routes
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.httpsend.httpSend
import rego4k.stdlib.stdlib
import rego4k.re2.Re2Engine

/** Makes an engine whose `http.send` calls a handler in memory, and an engine whose `http.send` calls a client with the [token]. */
fun httpSendEngines(token: String) {
    // example http-send-handlers
    // a test, in memory
    Rego(
        Builtins.Pure.stdlib(Re2Engine) +
            Builtins.httpSend(
                routes("/users/{id}" bind GET to { Response(OK).body("{}") }),
            ),
    )
    // production
    Rego(
        Builtins.Pure.stdlib(Re2Engine) +
            Builtins.httpSend(ClientFilters.BearerAuth(token).then(JavaHttpClient())),
    )
    // example end
}
