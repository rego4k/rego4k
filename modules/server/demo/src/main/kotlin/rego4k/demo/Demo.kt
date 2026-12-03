package rego4k.demo

import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.with
import org.http4k.routing.bind
import org.http4k.routing.orElse
import org.http4k.routing.routes
import rego4k.demo.bundles.DemoBundles
import rego4k.demo.pages.DEBUGGER_FRAME
import rego4k.demo.pages.DOCS_FRAME
import rego4k.demo.pages.PolicyPages
import rego4k.demo.pages.languageServerRoute
import rego4k.server.DecisionServer
import rego4k.server.debugger.DebuggerModule
import rego4k.server.docs.ApiDocs
import rego4k.server.opa.OpaApi
import rego4k.server.signing.SignedDecisions
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.signer.SigningKey
import rego4k.signing.verifier.Key
import rego4k.signing.verifier.Principal
import java.io.File

/**
 * The demo: the decision server with all its modules and the bundles of [DemoBundles], and the pages of the policies.
 * - `GET /` lists the policies, and `GET /policies/{name}` shows a policy with its examples (see [PolicyPages]).
 * - `/debugger/` is the debugger, with the bundles as its catalog and the navigation of the demo around it.
 * - `GET /openapi` shows the OpenAPI descriptions of the server and of the debugger, with the navigation of the demo.
 * - `GET /lsp` tells how to set up an editor for the language server, with the path of its start script [lspScript]
 *   (see [languageServerRoute]).
 * - All the other paths go to the decision server: OPA's REST API, for example `POST /v1/data/httpapi/authz/decision`
 *   and `POST /bundles/kubernetes/v1/data/kubernetes/admission/review`, the signed decisions below
 *   `/v1/signed/data`, and `GET /openapi.json`.
 *
 * The demo authenticates nobody. Each signed decision names the principal [VISITOR]. The signing key is the key of the
 * tests of `rego4k-signing-verifier`, in `keys/`: it is not a secret.
 */
class Demo(lspScript: File?) : HttpHandler {
    private val bundles = DemoBundles.hosted()

    private val server = DecisionServer(
        Filter { next -> { request -> next(request.with(SignedDecisions.principal of VISITOR)) } },
        listOf(
            ApiDocs.module(listOf("/openapi.json", "/debugger/openapi.json"), frame = DOCS_FRAME),
            OpaApi.module(bundles),
            SignedDecisions.module(bundles, SigningKey("rego4k-demo", Key(key("demo.key"), SignatureAlgorithm.ES256), key("demo-chain.pem"))),
            DebuggerModule.module(bundles, "/debugger", DEBUGGER_FRAME),
        ),
    )

    private val routes = routes(PolicyPages(bundles, server).routes, languageServerRoute(lspScript), orElse bind server)

    override fun invoke(request: Request): Response = routes(request)
}

/** The principal of each request to the demo, which authenticates nobody. */
private val VISITOR = Principal("rego4k-demo", "visitor")

/** The text of the key file [name] in `keys/`, next to this file. Gradle runs the demo in the directory of the module. */
private fun key(name: String) = File("src/main/kotlin/rego4k/demo/keys/$name").readText()
