package rego4k

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import rego4k.errors.RegoException
import rego4k.values.Bool
import rego4k.values.Obj
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

class PolicySourcesTest {
    private val rego = Rego()

    @Test
    fun `a module has its name and its source text`() {
        assertEquals("broken.rego", assertThrows<RegoException> { rego.compile(RegoFileName("broken.rego") to RegoFile("package broken\n\nallow if\n")) }.location?.file)
        val policy = rego.compile(RegoFileName("authz.rego") to RegoFile("package authz\n\nallow if input.admin\n"), RegoFileName("lib.rego") to RegoFile("package lib\n\nx := 1\n"))
        assertEquals(listOf(listOf("authz"), listOf("lib")), policy.compiled.packages)
        assertEquals(true, policy.allowed("data.authz.allow", Obj.of("admin" to Bool.TRUE)))
    }

    @Test
    fun `each rego file below a directory is a module, with its path as its name`(@TempDir dir: Path) {
        dir.resolve("policies/lib").createDirectories()
        dir.resolve("policies/authz.rego").writeText("package authz\n\nallow if data.lib.admin\n")
        dir.resolve("policies/lib/admin.rego").writeText("package lib\n\nadmin if input.admin\n")
        dir.resolve("policies/lib/data.json").writeText("{}")
        val policy = rego.compile(dir.resolve("policies"))
        assertEquals(listOf(listOf("authz"), listOf("lib")), policy.compiled.packages)
        assertEquals(true, policy.allowed("data.authz.allow", Obj.of("admin" to Bool.TRUE)))
    }

    @Test
    fun `a path can name a module file, and the name of the module is the path`(@TempDir dir: Path) {
        val file = dir.resolve("broken.rego")
        file.writeText("package broken\n\nallow if\n")
        assertEquals(file.toString(), assertThrows<RegoException> { rego.compile(file) }.location?.file)
    }
}
