package rego4k.debugger.recordings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.openqa.selenium.By
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.debugger.pages.DebuggerPage
import rego4k.debugger.server.Debugger
import rego4k.re2.Re2Engine
import rego4k.stdlib.stdlib

/** The page shows the output of `print` until the step of the replay, below the status line. */
class PrintTest {
    private val page = DebuggerPage(Debugger(Rego(Builtins.Pure.stdlib(Re2Engine))))

    private fun notes() = page.driver.findElements(By.cssSelector(".status.note")).map { it.text }

    @Test
    fun `the page shows the output of print`() {
        page.debug("package p\n\nallow if {\n    print(\"role\", input.user.roles[1])\n}\n", "data.p.allow")
        assertEquals(emptyList<String>(), notes())
        page.click("continue")
        assertEquals(listOf("print: role admin"), notes())
    }
}
