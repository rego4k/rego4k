package rego4k.examples.docs.testing

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The programs of the docs page "Tests of Rego" (`site/content/pages/docs/testing.md`). */
class RegoTestRunsTest {
    @Test
    fun `the runner runs the three tests of the guides, and gives the text of opa test -v`() {
        val (results, report) = testResults()
        assertEquals(listOf("test_an_admin_can_delete", "test_a_viewer_cannot_delete", "test_a_viewer_can_read"), results.map { it.name })
        assertTrue(report.trimEnd().endsWith("PASS: 3/3"), report)
    }

    @Test
    fun `http send gets the response of the handler in memory`() {
        assertEquals("bob", managerOfAlice())
    }
}
