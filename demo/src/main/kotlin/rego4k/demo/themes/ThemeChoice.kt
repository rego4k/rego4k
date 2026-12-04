package rego4k.demo.themes

import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.button
import kotlinx.html.id
import kotlinx.html.title
import rego4k.debugger.components.webComponent
import rego4k.debugger.scripts.Themes

/**
 * A theme of the pages of the demo: [LIGHT], [DARK], or [SYSTEM], which follows `prefers-color-scheme`. The [label] is
 * the text of its button.
 */
enum class Theme(val label: String) {
    LIGHT("Light"),
    DARK("Dark"),
    SYSTEM("System");

    /** The value of the theme in the signal `$$choice` of `<theme-switch>`, and in `localStorage`. */
    val value: String get() = name.lowercase()
}

/**
 * The control of the theme in the navigation: the web component `<theme-switch>` of the debugger (see [Themes]), with a
 * button for each [Theme], in a group. A click sets the choice in the browser, with no request to the server. The
 * button of the choice has `aria-pressed="true"`. Before the component starts, the button of [Theme.SYSTEM] has it.
 */
fun FlowContent.themeChoice() {
    webComponent(Themes.THEME_SWITCH, "theme-choice") {
        id = "theme-choice"
        attributes["role"] = "group"
        attributes["aria-label"] = "Theme"
        for (theme in Theme.entries) {
            button(type = ButtonType.button) {
                id = "theme-${theme.value}"
                title = if (theme == Theme.SYSTEM) "Follow the colour scheme of the system" else "Use the ${theme.value} theme"
                attributes["aria-pressed"] = (theme == Theme.SYSTEM).toString()
                attributes["data-on:click"] = "\$\$choice = '${theme.value}'"
                attributes["data-attr:aria-pressed"] = "String(\$\$choice === '${theme.value}')"
                +theme.label
            }
        }
    }
}
