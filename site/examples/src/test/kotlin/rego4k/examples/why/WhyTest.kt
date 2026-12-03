package rego4k.examples.why

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str

/** The programs of the page "Why rego4k" (`site/content/pages/why.md`). */
class WhyTest {
    @Test
    fun `the shaken bundle keeps the shared rules without can_audit`() {
        val roles = shakenRoles()
        assertTrue("is_admin" in roles)
        assertFalse("can_audit(user)" in roles)   // the first comment names it
    }

    @Test
    fun `the partial evaluation gives two residual queries and no support modules`() {
        val (queries, support) = residualQueries()
        assertEquals(2, queries.size)
        // The term on the right of the first residual query is input.document.owner.
        assertEquals(Str("owner"), (((((queries[0] as Arr).items[0] as Obj)["terms"] as Arr).items[2] as Obj)["value"] as Arr).items[2].let { (it as Obj)["value"] })
        assertEquals(emptyList<Any>(), support)
    }

    @Test
    fun `a policy that calls http send gets the answer of the handler in memory`() {
        assertEquals(Str("bob"), managerOfAlice())
    }
}
