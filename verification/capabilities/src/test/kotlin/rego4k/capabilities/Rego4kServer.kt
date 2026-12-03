package rego4k.capabilities

import org.http4k.core.Filter
import org.http4k.core.NoOp
import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.bundles.errors.BundleException
import rego4k.errors.RegoException
import rego4k.opa.OpaException
import rego4k.opa.server.BundleActivation
import rego4k.opa.server.OpaServer
import rego4k.server.DecisionServer
import rego4k.server.bundles.HostedBundles
import rego4k.server.opa.OpaApi

/** rego4k's server with OPA's REST API (`OpaApi`), in the process. */
object Rego4kServer {
    /**
     * An [OpaServer] against a new rego4k server with [rego]. The server owns its default bundle, so its Policy API
     * rejects a module. Thus the activation reloads the default bundle with the bundle of the call. An error of Rego or of
     * the bundle becomes an [OpaException].
     */
    fun opaServer(rego: Rego): OpaServer {
        var current = Bundle()
        val bundles = HostedBundles(rego, { current })
        val activation = BundleActivation { bundle ->
            current = bundle
            try {
                bundles.reload()
            } catch (e: RegoException) {
                throw OpaException(e.report, e.errors, e)
            } catch (e: BundleException) {
                throw OpaException(e.message.orEmpty(), listOf(RegoException("", e.message.orEmpty())), e)
            }
            AutoCloseable { current = Bundle() }
        }
        return OpaServer(DecisionServer(Filter.NoOp, listOf(OpaApi.module(bundles))), activation)
    }
}
