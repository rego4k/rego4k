package rego4k.examples.server

import org.http4k.contract.bindContract
import org.http4k.contract.meta
import org.http4k.core.Filter
import org.http4k.core.Method.POST
import org.http4k.core.NoOp
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.NO_CONTENT
import rego4k.server.DecisionServer
import rego4k.server.ServerModule
import rego4k.server.bundles.HostedBundles
import rego4k.server.opa.OpaApi

/** A decision server with a module of the application: `POST /admin/reload` reads the default bundle of [bundles] again. */
fun serverWithReload(bundles: HostedBundles): DecisionServer {
    // example server-own-module
    val reload = ServerModule(
        "reload",
        listOf(
            "/admin/reload" meta {
                summary = "Reads the default bundle again"
            } bindContract POST to { _: Request ->
                bundles.reload()
                Response(NO_CONTENT)
            },
        ),
    )
    val server = DecisionServer(Filter.NoOp, listOf(OpaApi.module(bundles), reload))
    // example end
    return server
}
