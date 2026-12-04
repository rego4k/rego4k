package rego4k.examples.server

import org.http4k.core.Filter
import rego4k.server.DecisionServer
import rego4k.server.bundles.HostedBundles
import rego4k.server.debugger.DebuggerModule
import rego4k.server.docs.ApiDocs
import rego4k.server.opa.OpaApi
import rego4k.server.signing.SignedDecisions
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.signer.SigningKey
import rego4k.signing.verifier.Key
import java.nio.file.Path
import kotlin.io.path.readText

/**
 * A decision server with OPA's REST API, signed decisions, the debugger and the API docs. It signs with the key at
 * [leafKey], whose certificate chain is the PEM text [chain].
 */
fun decisionServer(authentication: Filter, bundles: HostedBundles, leafKey: Path, chain: String): DecisionServer {
    // example server-modules
    val signingKey = SigningKey(
        "decisions-2026",
        Key(leafKey.readText(), SignatureAlgorithm.ES256),
        chain
    )
    val server = DecisionServer(
        authentication,
        listOf(
            // first: it reads the modules after it
            ApiDocs.module(listOf("/openapi.json", "/debugger/openapi.json")),
            OpaApi.module(bundles),
            SignedDecisions.module(bundles, signingKey),
            DebuggerModule.module(bundles, "/debugger"),
        ),
    )
    // example end
    return server
}
