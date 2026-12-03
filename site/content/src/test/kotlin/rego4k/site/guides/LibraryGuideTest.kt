package rego4k.site.guides

import org.http4k.format.Jackson
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.caches.RegoCache
import rego4k.errors.RegoException
import rego4k.http4k.fromValue
import rego4k.http4k.toValue
import rego4k.site.Artifacts
import rego4k.stdlib.stdlib
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str
import java.io.File

/** The examples of the guide "Use rego4k in an existing application" (`pages/guides/library.md`). */
class LibraryGuideTest {
    /** The directory of the policies of the guides. */
    private val policies = File("src/test/kotlin/rego4k/site/guides/policies")

    @Test
    fun `the build file names modules of the repository`() {
        val buildFile = $$"""
            // example library-build-file
            dependencies {
                implementation(platform("dev.rego4k:rego4k-bom:$rego4kVersion"))
                implementation("dev.rego4k:rego4k-core")
                implementation("dev.rego4k:rego4k-builtins-stdlib-pure")
                implementation("dev.rego4k:rego4k-http4k-json")             // only to convert the JSON of http4k
                implementation("org.http4k:http4k-format-jackson")          // your JSON library, for example Jackson
            }
            // example end
        """
        assertEquals(emptyList<String>(), Artifacts.unknown(buildFile))
    }

    @Test
    fun `the application compiles the policy one time, and asks it for each request`() {
        val requestBody = """{"method": "GET", "user": {"name": "alice", "roles": ["viewer"]}}"""
        // example library-compile
        val rego = Rego(Builtins.stdlib)
        val policy = rego.compile(mapOf(RegoFileName("authz.rego") to RegoFile(File(policies, "authz.rego").readText())))
        // example end
        // example library-input
        val input = Jackson.toValue(Jackson.parse(requestBody))
        // example end
        // example library-decide
        val allowed = policy.allowed("data.authz.allow", input)                    // true only if the value is true
        val reasons = policy.eval("data.authz.reasons", input)?.let { Jackson.fromValue(it) }   // any value, as JSON
        // example end
        assertTrue(allowed)
        assertEquals(Jackson.parse("""["the user is not an admin"]"""), reasons)
        // example library-values
        val bob = Obj.of(
            "method" to Str("DELETE"),
            "user" to Obj.of("name" to Str("bob"), "roles" to Arr(listOf(Str("viewer")))),
        )
        // example end
        assertFalse(policy.allowed("data.authz.allow", bob))
        // example library-prepare
        val allow = policy.prepare("data.authz.allow")     // parses and compiles the query one time
        val decisions = listOf(input, bob).map { allow.allowed(it) }
        // example end
        assertEquals(listOf(true, false), decisions)
    }

    @Test
    fun `the application reads a bundle`() {
        val bundleDirectory = policies.toPath()
        // example library-bundle
        val rego = Rego(Builtins.stdlib)
        val bundle = Bundle.read(bundleDirectory)        // a directory or, with an InputStream, a .tar.gz file
        val policy = bundle.compile(rego)
        val data = bundle.data(rego)                     // the data files of the bundle, as one document
        // example end
        assertEquals(Obj.EMPTY, data)
        assertTrue(policy.allowed("data.authz.allow", Obj.of("user" to Obj.of("roles" to Arr(listOf(Str("admin")))))))
    }

    @Test
    fun `an engine keeps the compiled policies in a cache`() {
        // example library-cache
        val rego = Rego(Builtins.stdlib, cache = RegoCache(maxBytes = 64L * 1024 * 1024, maxEntries = 100))
        // example end
        val modules = mapOf(RegoFileName("authz.rego") to RegoFile(File(policies, "authz.rego").readText()))
        assertTrue(rego.compile(modules).compiled === rego.compile(modules).compiled)
    }

    @Test
    fun `an error of Rego is a RegoException`() {
        val rego = Rego(Builtins.stdlib)
        val source = "package broken\n\nallow if input.x ==\n"
        val error = assertThrows<RegoException> {
            // example library-errors
            try {
                rego.compile(mapOf(RegoFileName("broken.rego") to RegoFile(source)))
            } catch (e: RegoException) {
                log.error("${e.code}: ${e.message}")      // rego_parse_error: unexpected eof token
                throw e
            }
            // example end
        }
        assertEquals(listOf("rego_parse_error: unexpected eof token"), log.errors)
        assertEquals("broken.rego", error.location?.file)
    }

    private val log = Log()

    /** A log of the application. */
    private class Log {
        val errors = mutableListOf<String>()
        fun error(message: String) { errors += message }
    }
}
