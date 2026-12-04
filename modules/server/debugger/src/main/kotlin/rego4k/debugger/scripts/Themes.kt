package rego4k.debugger.scripts

import kotlinx.html.HEAD
import kotlinx.html.script
import kotlinx.html.unsafe
import java.security.MessageDigest
import java.util.Base64

/**
 * The theme of a page, `light` or `dark`: the attribute `data-theme` on `<html>`, which the tokens of the pages follow
 * (see `Tokens` of `rego4k-server-core`). Two scripts set it:
 * 1. [FIRST_PAINT], a small script in the `head` (see [firstPaint]). It sets the theme before the first paint: the
 *    choice in `localStorage` with the key `rego4k-theme`, or else the theme of `prefers-color-scheme`.
 * 2. The web component `<theme-switch>` ([Script.THEME_SWITCH], a Rocket component). It keeps the choice of the reader,
 *    `light`, `dark` or `system`, in its local signal `$$choice`. Its action `@choose(choice)` sets the theme and stores
 *    the choice. Its local signal `$$dark` is true when the page is dark. The host writes its buttons, with Datastar
 *    attributes that use the action and the signals:
 *
 * ```
 * webComponent(Themes.THEME_SWITCH) {
 *     button {
 *         attributes["data-on:click"] = "@choose('dark')"
 *         attributes["data-attr:aria-pressed"] = "String(\$\$choice === 'dark')"
 *         +"Dark"
 *     }
 * }
 * ```
 *
 * [FIRST_PAINT] is the only script of rego4k outside a web component: a component starts after the first paint, and
 * a page that changes its theme after the first paint flashes.
 */
object Themes {
    /** The tag of the web component. */
    const val THEME_SWITCH = "theme-switch"

    /** The script that sets the theme before the first paint: `first-paint.js`, next to this file. */
    val FIRST_PAINT: String = Themes::class.java.getResource("first-paint.js")!!.readText().trim()

    /**
     * The source of [FIRST_PAINT] for the `script-src` of a Content-Security-Policy: `'sha256-<base64>'`. It is the hash
     * of the text of the script, so it changes when the script changes.
     */
    val FIRST_PAINT_SOURCE: String =
        "'sha256-" + Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(FIRST_PAINT.toByteArray())) + "'"
}

/** Writes [Themes.FIRST_PAINT] as an inline script. Put it in the `head`, before the stylesheets. */
fun HEAD.firstPaint() {
    script { unsafe { +Themes.FIRST_PAINT } }
}
