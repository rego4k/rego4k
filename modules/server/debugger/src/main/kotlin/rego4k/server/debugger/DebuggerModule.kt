package rego4k.server.debugger

import rego4k.debugger.signals.EditorLimits
import org.http4k.core.Filter
import rego4k.debugger.tools.DebuggerTool
import rego4k.debugger.tools.opa.OPA_TOOLS
import rego4k.debugger.catalogs.BundleCatalog
import rego4k.debugger.components.DefaultComponents
import rego4k.debugger.components.PageFrame
import rego4k.debugger.server.Debugger
import rego4k.server.ServerModule
import rego4k.server.bundles.HostedBundles
import rego4k.server.mounts.Mount
import rego4k.server.styles.Tokens

/**
 * The module `debugger`: the policy debugger below a path of the server, for example `/debugger`. The debugger is
 * behind the authentication filter of the server, and it uses the `Rego` of the [HostedBundles], with its `RegoCache`.
 * Its catalog is the hosted bundles (see [ServerCatalog]).
 * - `GET /debugger/` is the page of the debugger with its example and the catalog. `GET /debugger` redirects to it,
 *   because the page sends each action to a path relative to its own URL.
 * - `GET /debugger/?bundle=billing&query=data.billing.allow&input={"amount": 5}` is the page with the files of the
 *   bundle `billing`, the query and the input (see `Debugger`). If the server has no such bundle, the response is 404.
 *
 * The [frame][PageFrame] writes the page around the debugger, for example the navigation of the application around
 * the server. The debugger keeps no state, so this works with many instances of the server.
 */
object DebuggerModule {
    /**
     * The module with the debugger of the [bundles] below the [path], in the [frame]. The [catalog] gives the bundles
     * that the page opens. An application can give its own, for example a `WritableCatalog` of the files of the
     * bundles, so that the page saves them. The [limits] limit the files of the page (see [EditorLimits]). The [tools] are the tools of the page,
     * for example the tests (see `DebuggerTool`). Give another list to leave out a tool or to add one. The
     * [tokens] give the colours, the fonts and the radii of the page (see [Tokens]).
     */
    @JvmStatic
    @JvmOverloads
    fun module(
        bundles: HostedBundles,
        path: String = "/debugger",
        frame: PageFrame = PageFrame.DEFAULT,
        catalog: BundleCatalog = ServerCatalog(bundles),
        limits: EditorLimits = EditorLimits.NONE,
        tools: List<DebuggerTool> = OPA_TOOLS,
        tokens: Tokens = Tokens.DEFAULT,
    ): ServerModule {
        val mount = Mount(path, Debugger(bundles.rego, DefaultComponents(tokens), catalog, frame, limits, tools))
        return ServerModule("debugger", emptyList(), Filter { next -> { request -> if (mount.contains(request)) mount(request) else next(request) } })
    }
}
