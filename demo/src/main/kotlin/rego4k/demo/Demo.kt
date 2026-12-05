package rego4k.demo

import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import org.http4k.core.Request
import org.http4k.core.Status.Companion.OK
import org.http4k.core.Method.GET
import org.http4k.core.Response
import org.http4k.core.then
import org.http4k.core.with
import org.http4k.routing.bind
import org.http4k.routing.ResourceLoader
import org.http4k.routing.orElse
import org.http4k.routing.routes
import org.http4k.routing.static
import rego4k.demo.bundles.DemoBundles
import rego4k.debugger.catalogs.BundleCatalog
import rego4k.debugger.scripts.Script
import rego4k.optins.Rego4kVolatile
import rego4k.demo.catalogs.DemoCatalog
import rego4k.demo.crawlers.Robots
import rego4k.demo.directories.DemoDirectory
import rego4k.budgets.Budget
import rego4k.demo.files.DemoFiles
import rego4k.demo.filters.ClientAddress
import rego4k.demo.filters.SecurityHeaders
import rego4k.demo.limits.DemoLimits
import rego4k.demo.pages.DEMO_TOKENS
import rego4k.demo.pages.PAGE_FRAME
import rego4k.demo.pages.TOKENS_PATH
import rego4k.demo.pages.DOCS_FRAME
import rego4k.demo.pages.decisions.DEMO_INCLUSIONS
import rego4k.demo.pages.PolicyPages
import rego4k.demo.verifications.DemoKeys
import rego4k.server.DecisionServer
import rego4k.server.debugger.DebuggerModule
import rego4k.server.docs.ApiDocs
import rego4k.server.opa.OpaApi
import rego4k.server.shaking.TreeShaking
import rego4k.server.signing.SignedDecisions
import rego4k.server.signing.inputs.SignedInputs
import rego4k.signing.verifier.Principal

/**
 * The demo: the decision server with all its modules and the bundles of the [directory], and the pages of the policies.
 * By default, the directory is the built-in bundles of [DemoBundles], which are read-only.
 * - `GET /robots.txt` keeps the crawlers from the pages with state and from the REST API (see [Robots]).
 * - `GET /` lists the policies, and `GET /policies/{name}` shows a policy with its examples (see [PolicyPages]).
 * - `/debugger/` is the debugger, with the bundles as its catalog ([DemoCatalog]) and the navigation of the demo around
 *   it. The debugger changes, adds, renames and deletes files on the page. If the directory is writable, the debugger
 *   saves the files of a bundle, and the pages make new bundles.
 * - `/shaking/` is the tree shaking page: what tree shaking does to each file of a bundle, for one or more entrypoints.
 *   It opens on the bundle of [DemoBundles.firstToShake] with the [DemoBundles.firstEntrypoints], and it has the
 *   navigation of the demo around it, as the debugger has.
 * - `GET /openapi` shows the OpenAPI descriptions of the server and of the debugger, with the navigation of the demo.
 * - `GET /design-system/...` gives the tokens, the assets and the fonts of the design system of rego4k.dev, which
 *   the pages load (see `DemoFiles`).
 * - All the other paths go to the decision server: OPA's REST API, for example `POST /v1/data/httpapi/authz/decision`
 *   and `POST /bundles/kubernetes/v1/data/kubernetes/admission/review`, the signed decisions below
 *   `/v1/signed/data`, the dry run of tree shaking at `/v1/shaking`, and `GET /openapi.json`.
 *
 * Each evaluation has the [budget] (see [DemoLimits]): the debugger, the decisions, the signed decisions and the REST API.
 * Each request goes through the [limits], and the debugger takes at most [DemoLimits.EDITOR]. The static files of the
 * pages do not: if the limits reject a script, each button of the page is dead until a reload. Each response has the
 * [SecurityHeaders], also a rejection.
 *
 * If there are [signedInputs], the signed decisions accept the signed input of an upstream, and the page of the
 * signed decisions has a field for it. Without them, the signed decisions ignore a signed input.
 *
 * A signed decision can include the input and the policy source, and never the data (see [DEMO_INCLUSIONS]).
 *
 * The demo authenticates nobody. Each signed decision names the principal [VISITOR]. The signing key is the key of the
 * tests of `rego4k-signing-verifier` (see [DemoKeys]): it is not a secret.
 */
class Demo(
    directory: DemoDirectory = DemoBundles.BUILT_IN,
    budget: Budget = DemoLimits.BUDGET,
    limits: Filter = DemoLimits.filter(ClientAddress.SOCKET),
    signedInputs: SignedInputs? = null,
) : HttpHandler {
    private val bundles = DemoBundles.hosted(directory, budget)

    /** The catalog of the pages and the debugger. It writes the files of the [directory] and reloads its bundles. */
    val catalog = DemoCatalog(directory, bundles)

    private val server = DecisionServer(
        Filter { next -> { request -> next(request.with(SignedDecisions.principal of VISITOR)) } },
        listOf(
            ApiDocs.module(listOf("/openapi.json", "/debugger/openapi.json"), frame = DOCS_FRAME, tokens = DEMO_TOKENS),
            OpaApi.module(bundles),
            SignedDecisions.module(bundles, DemoKeys.signingKey, signedInputs = signedInputs, inclusions = DEMO_INCLUSIONS),
            // The debugger can save only to a writable directory. With the built-in bundles, it changes the files only on
            // the page, and it has no Save and no note.
            DebuggerModule.module(bundles, "/debugger", PAGE_FRAME, if (directory.writable) catalog else object : BundleCatalog by catalog {}, DemoLimits.EDITOR, tokens = DEMO_TOKENS),
            TreeShaking.module(bundles, "/shaking", PAGE_FRAME, DEMO_TOKENS, DemoBundles.firstToShake(bundles), DemoBundles.firstEntrypoints(bundles)),
        ),
    )

    /** The static files of the pages: the scripts, the styles, the fonts and the images. */
    @OptIn(Rego4kVolatile::class)
    private val files = routes(
        Robots.route,
        "/design-system" bind static(ResourceLoader.Directory(DemoFiles.file("design-system").path)),
        TOKENS_PATH bind GET to { Response(OK).header("Content-Type", "text/css; charset=utf-8").body(DemoFiles.file("pages/tokens.css").readText()) },
        "/debugger" bind routes(Script.entries.map { it.route }),
        "/shaking" bind routes(Script.entries.map { it.route }),
    )

    private val routes: HttpHandler = SecurityHeaders.then(
        routes(files, orElse bind limits.then(routes(PolicyPages(directory, catalog, bundles, server, signedInputs != null).routes, orElse bind server))),
    )

    override fun invoke(request: Request): Response = routes(request)
}

/** The principal of each request to the demo, which authenticates nobody. */
private val VISITOR = Principal("rego4k-demo", "visitor")
