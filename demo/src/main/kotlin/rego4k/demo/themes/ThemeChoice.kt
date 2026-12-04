package rego4k.demo.themes

import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.HEAD
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.id
import kotlinx.html.script
import kotlinx.html.title

/**
 * A theme of the pages of the demo: [LIGHT], [DARK], or [SYSTEM], which follows `prefers-color-scheme`. A chosen theme
 * is the attribute `data-theme` on `<html>`, which the tokens of rego4k.dev and of the server modules follow. [SYSTEM]
 * removes the attribute. The [label] is the text of its button.
 */
enum class Theme(val label: String) {
    LIGHT("Light"),
    DARK("Dark"),
    SYSTEM("System");

    /** The value of the theme in `data-theme`, in `localStorage` and in the attribute `data-theme-choice` of its button. */
    val value: String get() = name.lowercase()
}

/**
 * The control of the theme in the navigation: a button for each [Theme], in a group. The button of the theme of the page
 * has `aria-pressed="true"`. A click runs `theme.js` (see [themeScript]) in the browser, with no request to the server.
 */
fun FlowContent.themeChoice() {
    div("theme-choice") {
        id = "theme-choice"
        attributes["role"] = "group"
        attributes["aria-label"] = "Theme"
        for (theme in Theme.entries) {
            button(type = ButtonType.button) {
                id = "theme-${theme.value}"
                title = if (theme == Theme.SYSTEM) "Follow the colour scheme of the system" else "Use the ${theme.value} theme"
                attributes["data-theme-choice"] = theme.value
                attributes["aria-pressed"] = (theme == Theme.SYSTEM).toString()
                +theme.label
            }
        }
    }
}

/**
 * The script of the theme in the `head`: `theme.js` next to this file, which the demo serves at [THEME_SCRIPT_PATH].
 * It is not a module and not deferred, so it runs before the first paint. If the visitor chose a theme, it is in
 * `localStorage` with the key `rego4k-theme`, as on rego4k.dev, and the script puts it on `<html>` as `data-theme`.
 * Without a choice, the tokens follow `prefers-color-scheme`. A click on a button of [themeChoice] stores the theme, or
 * removes it for [Theme.SYSTEM], and marks the button of the theme with `aria-pressed`.
 */
fun HEAD.themeScript() {
    script(src = THEME_SCRIPT_PATH) {}
}

/** The path of `theme.js` in the demo. */
const val THEME_SCRIPT_PATH = "/theme.js"
