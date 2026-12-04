package rego4k.examples.debugger

import org.http4k.core.Filter
import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.debugger.components.PageFrame
import rego4k.examples.policies
import rego4k.server.DecisionServer
import rego4k.server.bundles.HostedBundles
import rego4k.server.debugger.DebuggerModule
import rego4k.server.opa.OpaApi

/** A decision server for the policies of the guides, with the debugger below `/debugger`, in the page [frame]. */
fun serverWithDebugger(rego: Rego, authentication: Filter, frame: PageFrame): DecisionServer {
    // example debugger-module
    val bundles = HostedBundles(rego, { Bundle.read(policies) })
    val server = DecisionServer(
        authentication,
        listOf(
            OpaApi.module(bundles),
            DebuggerModule.module(bundles, "/debugger", frame)
        )
    )
    // example end
    return server
}
