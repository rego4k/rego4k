package rego4k.httpsend.exchanges

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The tests of [isJsonContentType]. */
class ContentTypesTest {
    @Test
    fun `application json and a subtype that ends with +json are JSON`() {
        assertTrue(isJsonContentType("Application/JSON; charset=utf-8"))
        assertTrue(isJsonContentType("application/problem+json"))
    }

    @Test
    fun `other types and a bad media type are not JSON`() {
        assertFalse(isJsonContentType("text/json"))
        assertFalse(isJsonContentType("application/json; charset"))
    }
}
