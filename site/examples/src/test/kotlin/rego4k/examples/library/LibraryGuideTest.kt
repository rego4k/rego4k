package rego4k.examples.library

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.errors.RegoException
import rego4k.examples.policies
import rego4k.values.Value
import rego4k.values.Obj

/** The programs of the guide "Use rego4k in an existing application" (`site/content/pages/guides/library.md`). */
class LibraryGuideTest {
    private val authorization = Authorization()
    private val admin = Value.of(mapOf("method" to "DELETE", "user" to mapOf("roles" to listOf("admin"))))

    @Test
    fun `the policy allows a viewer to read, and gives the reasons`() {
        val answer = authorization.answer("""{"method": "GET", "user": {"name": "alice", "roles": ["viewer"]}}""")
        assertTrue(answer.allowed)
        assertEquals(setOf("the user is not an admin"), answer.reasons)
    }

    @Test
    fun `the policy does not allow a viewer to delete`() {
        assertFalse(authorization.bobCanDelete())
        assertTrue(authorization.allowed(admin))
    }

    @Test
    fun `a service reads a bundle, and gives its data to each query`() {
        val bundle = BundleAuthorization(policies)
        assertEquals(Obj.EMPTY, bundle.data)
        assertTrue(bundle.allowed(admin))
    }

    @Test
    fun `an engine keeps the compiled policies in a cache`() {
        val rego = cachedRego()
        assertTrue(rego.compile(mapOf()).compiled === rego.compile(mapOf()).compiled)
    }

    @Test
    fun `an error of Rego is a RegoException, and the service logs it`() {
        val errors = mutableListOf<String>()
        val error = assertThrows<RegoException> { compileOrLog("package broken\n\nallow if input.x ==\n") { errors += it } }
        assertEquals(listOf("rego_parse_error: unexpected eof token"), errors)
        assertEquals("broken.rego", error.location?.file)
    }

    @Test
    fun `Moshi and Kondor read the same input`() {
        val (withMoshi, withKondor) = inputs("""{"method": "GET", "user": {"name": "alice", "roles": ["viewer"], "age": 42}}""")
        assertEquals(withMoshi, withKondor)
        assertEquals(Value.of(mapOf("method" to "GET", "user" to mapOf("name" to "alice", "roles" to listOf("viewer"), "age" to 42))), withMoshi)
    }
}
