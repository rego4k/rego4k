package rego4k.demo.filters

import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import rego4k.debugger.scripts.Themes

/**
 * Adds the security headers of the demo to each response:
 * - `Content-Security-Policy`: [CONTENT_SECURITY_POLICY]. No other site can show the demo in a frame.
 * - `X-Content-Type-Options: nosniff`: a browser uses the `Content-Type` of a response, and does not guess one.
 * - `Referrer-Policy: strict-origin-when-cross-origin`: a link to another site sends only the origin of the demo.
 *
 * The filter adds no CORS headers. http4k has no filter for these headers, so the demo has its own.
 */
object SecurityHeaders : Filter {
    /**
     * The sources that the pages load: the scripts, the styles, the fonts and the images of the demo, the stylesheet of
     * the fonts from Fontshare, and the font files from Fontshare. Datastar makes a function from the text of each
     * `data-*` attribute, so the scripts need `'unsafe-eval'`. The only inline script is `Themes.FIRST_PAINT`, which the
     * policy allows by its hash (`Themes.FIRST_PAINT_SOURCE`), so the scripts need no `'unsafe-inline'`. The pages have
     * a `style` element and `style` attributes, so the styles need `'unsafe-inline'`.
     */
    val CONTENT_SECURITY_POLICY = "default-src 'self'; " +
        "script-src 'self' 'unsafe-eval' ${Themes.FIRST_PAINT_SOURCE}; " +
        "style-src 'self' 'unsafe-inline' https://api.fontshare.com; " +
        "font-src 'self' https://api.fontshare.com https://cdn.fontshare.com; " +
        "img-src 'self' data:; " +
        "connect-src 'self'; " +
        "object-src 'none'; " +
        "base-uri 'self'; " +
        "form-action 'self'; " +
        "frame-ancestors 'none'"

    override fun invoke(next: HttpHandler): HttpHandler = { request ->
        next(request)
            .header("Content-Security-Policy", CONTENT_SECURITY_POLICY)
            .header("X-Content-Type-Options", "nosniff")
            .header("Referrer-Policy", "strict-origin-when-cross-origin")
    }
}
