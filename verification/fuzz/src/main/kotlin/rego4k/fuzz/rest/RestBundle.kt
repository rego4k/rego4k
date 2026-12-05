package rego4k.fuzz.rest

import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.caches.RegoCache
import rego4k.fuzz.engines.BUILTINS
import rego4k.server.DecisionServer
import rego4k.server.bundles.HostedBundles
import rego4k.server.opa.OpaApi

/**
 * The bundle that the REST target hosts. It has a few rules and some base data, so that the shared API has documents to
 * read (`/v1/data/authz/allow`), a query to run (`data.authz.allow`), a query to compile with an unknown input, and
 * policies to list. The bundle owns all the paths of `data`, so a write to `/v1/data` or `/v1/policies` is rejected by
 * both engines, and the state of the OPA server does not change between the requests.
 */
val REST_BUNDLE_FILES: List<Pair<String, ByteArray>> = listOf(
    "policy.rego" to """
        package authz

        default allow := false

        allow if { input.user == data.admins[_] }

        big contains n if { some n in input.nums; n > 1 }
    """.trimIndent().toByteArray(),
    "data.json" to """{"admins": ["alice", "bob"]}""".toByteArray(),
)

/** The bundle of the REST target as a `Bundle` object. The target hosts it in rego4k and writes it for OPA. */
fun restBundle(): Bundle = Bundle.of(REST_BUNDLE_FILES)

/** The rego4k handler of the REST target: OPA's REST API for the [bundle], with no authentication. */
fun rego4kRestHandler(bundle: Bundle): HttpHandler {
    val rego = Rego(BUILTINS, cache = RegoCache())
    val bundles = HostedBundles(rego, { bundle })
    return DecisionServer(Filter { next -> next }, listOf(OpaApi.module(bundles)))
}
