package rego4k.opa.commandline

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.bundles.shaking.WasmModules
import rego4k.bundles.shaking.shake
import rego4k.bundles.shaking.withWasmOf
import rego4k.encodings.JsonReader
import rego4k.opa.Opa
import rego4k.opa.OpaException
import rego4k.opa.rebuiltBy
import rego4k.stdlib.stdlib
import rego4k.values.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Path
import kotlin.io.path.outputStream
import kotlin.io.path.writeText
import rego4k.re2.Re2Engine

/**
 * These tests run the opa binary in `OPA_BIN` or in `.bench-tools/opa`. Without it, the tests that need it do not run.
 * They compare the decisions of rego4k with the decisions of `opa eval -b`. If a bundle has a wasm module for the query,
 * `opa eval -b` uses it. (`opa eval -t wasm` fails with the binary of `.bench-tools`: "wasm target not supported".)
 */
class CommandLineOpaTest {
    private val binary = File(System.getenv("OPA_BIN") ?: "../../../.bench-tools/opa")
    private val rego = Rego(Builtins.stdlib.pure(Re2Engine))

    private val sources = Bundle.of(listOf(
        ".manifest" to """{"revision": "r1", "roots": ["authz", "lib", "roles"]}""",
        "authz/policy.rego" to "package authz\n\nimport data.lib.roles\n\nallow if roles.is_admin(input.user)\n",
        "lib/roles.rego" to "package lib.roles\n\nis_admin(user) if user in data.roles.admins\n\ncan_audit(user) if user in data.roles.auditors\n",
        "roles/data.json" to """{"admins": ["alice"], "auditors": ["bob"]}""",
    ).map { (path, text) -> path to text.toByteArray() })

    private fun opa(): Opa {
        assumeTrue(binary.canExecute(), "no opa binary")
        return Opa.cli(binary.absolutePath)
    }

    /**
     * The bundle with its Rego and a wasm module for `authz/allow`. A bundle that `opa build -t wasm` writes is not
     * correct for this test, because it has no Rego for its entrypoints.
     */
    private fun withWasm() = sources.withWasmOf(opa().buildWasm(sources, listOf("authz/allow")))

    private fun bytes(bundle: Bundle) = ByteArrayOutputStream().also { bundle.write(it) }.toByteArray()

    /** The value of `data.authz.allow` for [user], from `opa eval -b` on [bundle]. Null if it is undefined. */
    private fun opaAllow(dir: Path, bundle: Bundle, user: String): Value? {
        dir.resolve("bundle.tar.gz").outputStream().use { bundle.write(it) }
        dir.resolve("input.json").writeText("""{"user": "$user"}""")
        val process = ProcessBuilder(binary.absolutePath, "eval", "-b", "bundle.tar.gz", "-i", "input.json", "-f", "json", "data.authz.allow")
            .directory(dir.toFile()).redirectErrorStream(true).start()
        val output = process.inputStream.readAllBytes().toString(Charsets.UTF_8)
        assertEquals(0, process.waitFor(), output)
        val result = (JsonReader.parse(output) as Obj)["result"] as Arr? ?: return null
        return (((result.items.single() as Obj)["expressions"] as Arr).items.single() as Obj)["value"]
    }

    private fun regoAllow(bundle: Bundle, user: String): Value? =
        bundle.compile(rego).eval("data.authz.allow", Obj.of("user" to Str(user)), bundle.data(rego))

    @Test
    fun `by default, OPA accepts the shaken bundle without wasm, and gives the decisions of rego4k`(@TempDir dir: Path) {
        val shaken = withWasm().shake(rego, "authz/allow").bundle
        assertEquals(emptyMap<String, Any>(), shaken.wasmModules)
        assertEquals("""{"revision":"r1","roots":["authz","lib","roles"]}""", shaken.manifest?.text)
        for (user in listOf("alice", "bob")) assertEquals(regoAllow(shaken, user), opaAllow(dir, shaken, user), user)
    }

    /** Without the Rego, only the wasm module can give the decision. */
    @Test
    fun `the rebuild gives the shaken bundle a wasm module from the shaken Rego, and OPA gives the decisions of rego4k`(@TempDir dir: Path) {
        val original = withWasm()
        val shaken = original.shake(rego, "authz/allow", wasm = WasmModules.rebuiltBy(opa())).bundle

        assertEquals(setOf("/policy.wasm"), shaken.wasmModules.keys)
        assertEquals(Arr(listOf(Obj.of("entrypoint" to Str("authz/allow"), "module" to Str("/policy.wasm")))), shaken.manifest?.wasm)
        for (user in listOf("alice", "bob")) {
            assertEquals(regoAllow(shaken, user), opaAllow(dir, shaken, user), user)
            assertEquals(regoAllow(shaken, user), opaAllow(dir, shaken.copy(modules = emptyMap()), user), user)
        }
    }

    @Test
    fun `the rebuild gives the same bytes each time, also after a change to unreachable Rego`() {
        val original = withWasm()
        val changed = original.copy(modules = original.modules + mapOf(
            RegoFileName("lib/roles.rego") to RegoFile("package lib.roles\n\nis_admin(user) if user in data.roles.admins\n\ncan_audit(user) if user == \"carol\"\n"),
            RegoFileName("lib/time.rego") to RegoFile("package lib.time\n\nweekend if time.weekday(time.now_ns()) == \"Sunday\"\n"),
        ))
        val first = original.shake(rego, "authz/allow", wasm = WasmModules.rebuiltBy(opa())).bundle
        assertArrayEquals(bytes(first), bytes(original.shake(rego, "authz/allow", wasm = WasmModules.rebuiltBy(opa())).bundle))
        assertArrayEquals(bytes(first), bytes(changed.shake(rego, "authz/allow", wasm = WasmModules.rebuiltBy(opa())).bundle))
    }

    @Test
    fun `if opa fails, the exception has the error of opa`() {
        val opa = opa() // outside assertThrows, so that a missing binary skips the test
        val e = assertThrows<OpaException> { opa.buildWasm(sources, listOf("authz/nothing")) }
        assertTrue(e.message!!.contains("entrypoint \"authz/nothing\" does not refer to a rule or policy decision"), e.message)
    }

    @Test
    fun `if there is no opa binary, the exception tells which binary`() {
        val e = assertThrows<OpaException> { Opa.cli("/no/such/opa").buildWasm(sources, listOf("authz/allow")) }
        assertTrue(e.message!!.startsWith("cannot start /no/such/opa"), e.message)
    }
}
