package rego4k.examples.server

import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import org.http4k.core.Method.GET
import org.http4k.core.then
import org.http4k.routing.bind
import org.http4k.routing.routes
import rego4k.server.DecisionServer
import rego4k.server.mounts.Mount

/** A host application: its page [home], and the decision [server] below `/tools/policies/opa`, behind [hostFilter]. */
fun hostApplication(hostFilter: Filter, home: HttpHandler, server: DecisionServer): HttpHandler {
    // example server-mount
    val application = hostFilter.then(
        routes(
            "/home" bind GET to home,
            Mount("/tools/policies/opa", server).route
        )
    )
    // example end
    return application
}
