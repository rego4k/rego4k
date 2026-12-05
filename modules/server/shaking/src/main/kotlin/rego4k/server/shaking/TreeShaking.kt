package rego4k.server.shaking

import org.http4k.core.Filter
import rego4k.debugger.components.PageFrame
import rego4k.server.ServerModule
import rego4k.server.bundles.HostedBundles
import rego4k.server.mounts.Mount
import rego4k.server.styles.Tokens
import rego4k.server.shaking.api.DryRunRoutes
import rego4k.server.shaking.pages.ShakingPage
import rego4k.signing.verifier.bundles.BundleName

/**
 * The module `shaking`: the dry run of tree shaking (`Bundle.shakeDryRun`) for the bundles of a [HostedBundles].
 * - `GET /v1/shaking?entrypoint=authz/allow` and `GET /bundles/{name}/v1/shaking?entrypoint=authz/allow` give the dry
 *   run as JSON (see [DryRunRoutes]). They are routes of the contract of the server.
 * - The tree shaking page is below a path, for example `/shaking/` (see [ShakingPage]). `GET /shaking` redirects to it,
 *   because the page sends each action to a path relative to its own URL.
 *
 * The [frame][PageFrame] writes the document around the page, for example the navigation of the application. The page
 * keeps no state, so this works with many instances of the server.
 */
object TreeShaking {
    /**
     * The module with the routes of the dry run of the [bundles], and the page below the [path], in the [frame]. The
     * [tokens] give the colours, the fonts and the radii of the page (see [Tokens]). Without a bundle in its URL, the page
     * shows the [firstBundle], and shakes it for the [firstEntrypoints]. If these are empty, it shakes the default
     * entrypoint of the bundle.
     */
    @JvmStatic
    @JvmOverloads
    fun module(
        bundles: HostedBundles,
        path: String = "/shaking",
        frame: PageFrame = PageFrame.DEFAULT,
        tokens: Tokens = Tokens.DEFAULT,
        firstBundle: BundleName = HostedBundles.DEFAULT,
        firstEntrypoints: List<String> = emptyList(),
    ): ServerModule {
        val mount = Mount(path, ShakingPage(bundles, frame, tokens, firstBundle = firstBundle, firstEntrypoints = firstEntrypoints))
        return ServerModule("shaking", DryRunRoutes(bundles).routes, Filter { next -> { request -> if (mount.contains(request)) mount(request) else next(request) } })
    }
}
