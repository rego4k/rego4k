package rego4k.debugger.pages

import org.http4k.core.HttpHandler
import org.http4k.webdriver.datastar.DatastarWebDriver
import org.openqa.selenium.By
import rego4k.debugger.DATA
import rego4k.debugger.INPUT

/**
 * The page of the debugger in `DatastarWebDriver`: a browser in memory that runs the Datastar attributes of the page,
 * and sends each action to the [debugger] in the same process. It does not run JavaScript, so a test clicks the button
 * of a key.
 */
class DebuggerPage(debugger: HttpHandler) {
    val driver = DatastarWebDriver(debugger).apply { get("/") }

    /** Writes the [policy], the [query] and the documents into the editors. */
    fun write(policy: String, query: String, input: String = INPUT, data: String = DATA) {
        type("editor", policy)
        type("query", query)
        type("input", input)
        type("data", data)
    }

    /** Writes the [policy] and the [query] into the editors, and starts a replay. */
    fun debug(policy: String, query: String) {
        write(policy, query)
        click("start")
    }

    fun type(id: String, text: String) = element(id).sendKeys(text)

    fun click(id: String) = element(id).click()

    /** Clicks [id] until the status line contains [text]. It fails at the end of the evaluation. */
    fun clickUntil(id: String, text: String) {
        while (text !in status()) {
            check(status().startsWith("Paused")) { "the evaluation ended before \"$text\"" }
            click(id)
        }
    }

    fun text(id: String): String = element(id).text

    fun status() = text("status")

    fun enabled(id: String) = element(id).isEnabled

    /** Clicks the tab of the source [name]. */
    fun tab(name: String) = driver.findElements(By.cssSelector("#tabs button")).single { it.text == name }.click()

    /** Clicks the line number [row] of the code view: it sets or removes a breakpoint. */
    fun toggleBreakpoint(row: Int) = driver.findElements(By.cssSelector("#code .number"))[row - 1].click()

    /** The texts of the elements that match the CSS [selector]. */
    fun texts(selector: String): List<String> = driver.findElements(By.cssSelector(selector)).map { it.text }

    /** The bindings in the table, as `name=value` lines. */
    fun bindings(): List<String> = driver.findElements(By.cssSelector("#bindings tr")).map { row ->
        row.findElements(By.tagName("td")).joinToString("=") { it.text }
    }

    private fun element(id: String) = driver.findElement(By.id(id))
}
