package rego4k.caches

import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test

class CanonicalFormTest {
    private fun sha256(write: CanonicalForm.() -> Unit) = CanonicalForm().apply(write).sha256()

    @Test
    fun `the length of each text separates two texts`() {
        assertNotEquals(sha256 { text("ab"); text("c") }, sha256 { text("a"); text("bc") })
    }

    @Test
    fun `each size is a part of the form`() {
        assertNotEquals(sha256 { size(1) }, sha256 { size(2) })
    }
}
