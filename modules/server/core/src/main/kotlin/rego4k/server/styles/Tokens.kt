package rego4k.server.styles

/**
 * The design tokens of the pages of the server modules: the CSS custom properties that give each colour, font and radius
 * of their stylesheets. The pages write [head] in their `head`, before their own stylesheets:
 * 1. the default tokens, `tokens.css` next to this file ([DEFAULT_CSS]), with a light and a dark theme;
 * 2. then a link to each of the [stylesheets] of the host, in their order.
 *
 * Thus a rule of a host stylesheet changes any token. Give a URL that the host serves, for example `/brand/tokens.css`.
 *
 * ```
 * val tokens = Tokens(listOf("/brand/tokens.css"))      // :root { --accent: #7b1fa2; --mono: "JetBrains Mono", monospace; }
 * DebuggerModule.module(bundles, tokens = tokens)
 * TreeShaking.module(bundles, tokens = tokens)
 * ```
 *
 * The dark theme applies when the system prefers it and `<html>` has no `data-theme="light"`, or when `<html>` has
 * `data-theme="dark"`, as on rego4k.dev.
 */
class Tokens(val stylesheets: List<String> = emptyList()) {
    /** The HTML of the tokens in the `head`: a `style` element with the default tokens, then a `link` to each stylesheet. */
    val head: String
        get() = "<style>$DEFAULT_CSS</style>" + stylesheets.joinToString("") { """<link rel="stylesheet" href="${attribute(it)}">""" }

    companion object {
        /** The default tokens, with no stylesheet of a host. */
        val DEFAULT = Tokens()

        /** The text of `tokens.css`, next to this file. The build copies it to the classes (see `page-files`). */
        val DEFAULT_CSS: String = Tokens::class.java.getResource("tokens.css")!!.readText()

        /**
         * The values of the stylesheet [css] that do not come from a token: a colour (a hex colour, `rgb()`, `rgba()`,
         * `hsl()` or `hsla()`), a font family that is not a `var()`, and a radius that is not a `var()`, `0` or `50%`. A
         * stylesheet of a module gives each such value with a token, so that a host can change it. Comments do not count.
         */
        fun literals(css: String): List<String> = DECLARATION.findAll(css.replace(COMMENT, "")).flatMap { match ->
            val (property, value) = match.destructured
            val text = "$property: ${value.trim()}"
            val words = value.trim().split(Regex("\\s+"))
            when {
                property == "font-family" || property == "font" -> listOf(text).filterNot { "var(" in value || value.trim() == "inherit" }
                property.endsWith("radius") -> listOf(text).filterNot { words.all { it == "0" || it == "50%" || it.startsWith("var(") } }
                else -> COLOUR.findAll(value).map { it.value }.toList()
            }
        }.toList()

        private val COMMENT = Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL)
        private val DECLARATION = Regex("[{;]\\s*([a-z-]+)\\s*:\\s*([^;{}]*)")
        private val COLOUR = Regex("#[0-9a-fA-F]{3,8}\\b|\\b(rgba?|hsla?)\\([^)]*\\)")
    }
}

/** The [text] for an attribute in double quotes. */
private fun attribute(text: String) = text.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;")
