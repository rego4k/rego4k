package rego4k.examples.server

import org.http4k.core.Filter
import org.http4k.server.Http4kServer
import org.http4k.server.SunHttp
import org.http4k.server.asServer
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.caches.RegoCache
import rego4k.examples.policies
import rego4k.provided.provided
import rego4k.server.DecisionServer
import rego4k.server.bundles.HostedBundles
import rego4k.server.opa.OpaApi
import rego4k.stdlib.stdlib
import rego4k.re2.Re2Engine

/** Starts a decision server on [port], with OPA's REST API for the policies of the guides, behind [authentication]. */
fun startDecisionServer(port: Int, authentication: Filter): Http4kServer {
    // example server-start
    val rego = Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided, cache = RegoCache(maxBytes = 64L * 1024 * 1024))
    val bundles = HostedBundles(rego, { Bundle.read(policies) })
    val server = DecisionServer(authentication, listOf(OpaApi.module(bundles)))
    val running = server.asServer(SunHttp(port)).start()
    // example end
    return running
}
