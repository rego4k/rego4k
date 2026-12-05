package rego4k.debugger.pages

import kotlinx.html.FlowContent
import kotlinx.html.HEAD
import kotlinx.html.button
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.li
import kotlinx.html.ol
import kotlinx.html.p
import kotlinx.html.style
import kotlinx.html.unsafe
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.openqa.selenium.By
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.debugger.POLICY
import rego4k.debugger.components.DefaultComponents
import rego4k.debugger.components.bind
import rego4k.debugger.components.on
import rego4k.debugger.models.CodeView
import rego4k.debugger.models.Field
import rego4k.debugger.models.Messages
import rego4k.debugger.models.Toolbar
import rego4k.debugger.server.Debugger
import rego4k.stdlib.stdlib
import rego4k.re2.Re2Engine

/** A client can give its own components. The page then has the markup of the client, and still steps through a policy. */
class ComponentsTest {
    /** Plain components: a list of lines, plain buttons and a paragraph for the status. */
    private class Plain : DefaultComponents() {
        override fun HEAD.styles() = style { unsafe { +"body { font-family: serif; }" } }

        override fun FlowContent.toolbar(toolbar: Toolbar) {
            input { id = "query"; bind(Field.QUERY) }
            for (command in toolbar.buttons) button(classes = "plain") { id = "plain-${command.id}"; on(command.action); +command.label }
        }

        override fun FlowContent.messages(messages: Messages) = p { id = "plain-status"; +messages.status }

        override fun FlowContent.code(code: CodeView) = ol {
            id = "plain-code"
            for (line in code.lines) li(if (line.current) "here" else null) { line.toggle?.let { on(it) }; +(line.before + line.marked.orEmpty() + line.after).joinToString("") { it.text } }
        }
    }

    @Test
    fun `custom components step through a policy`() {
        val page = DebuggerPage(Debugger(Rego(Builtins.Pure.stdlib(Re2Engine)), Plain()))
        page.write(POLICY, "x := data.app.allow")
        page.click("plain-start")
        assertEquals("Paused at step 5: Enter data.app.allow", page.text("plain-status"))
        repeat(3) { page.click("plain-step_back") }
        assertEquals("Paused at step 2: Eval x = data.app.allow", page.text("plain-status"))
        assertEquals(listOf("x := data.app.allow"), page.texts("#plain-code .here"))
        page.focus("policy.rego")
        page.driver.findElements(By.cssSelector("#plain-code li"))[6].click()
        page.click("plain-continue")
        assertEquals(listOf("role in data.admins"), page.texts("#plain-code .here").map { it.trim() })
        assertEquals(listOf("plain"), page.driver.findElements(By.id("plain-edit")).map { it.getDomAttribute("class") })
    }
}
