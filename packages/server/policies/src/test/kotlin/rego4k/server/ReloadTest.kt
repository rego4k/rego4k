package rego4k.server

import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import rego4k.bundles.Bundle
import rego4k.errors.RegoException
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

class ReloadTest {
    private val request = Request(POST, "/v1/data/authz/allow").header("Authorization", "Bearer alice").body("""{"input": {"user": "alice"}}""")

    @Test
    fun `the server reads the bundle again when it reloads, and keeps its policy if the new bundle fails`(@TempDir dir: Path) {
        val policy = dir.resolve("authz").createDirectories().resolve("policy.rego")
        policy.writeText("package authz\n\nallow := true\n")
        val bundles = TestServers.bundles { Bundle.read(dir) }
        val server = TestServers.server(bundles)
        assertEquals("""{"result":true}""", server(request).bodyString())

        policy.writeText("package authz\n\nallow := false\n")
        assertEquals("""{"result":true}""", server(request).bodyString())
        bundles.reload()
        assertEquals("""{"result":false}""", server(request).bodyString())

        policy.writeText("package authz\n\nallow := \n")
        assertThrows<RegoException> { bundles.reload() }
        assertEquals("""{"result":false}""", server(request).bodyString())
    }
}
