package rego4k.sources

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtin
import rego4k.builtins.Builtins
import rego4k.builtins.BuiltinException
import rego4k.errors.RegoException
import rego4k.values.*

/** `Prepared.recorded` evaluates with lazy documents, and gives the reads that the result depends on. */
class RecordedTest {
    private val swallow = Builtin.Pure("swallow", 1) { args -> try { Str(args[0].toString()) } catch (e: Exception) { throw BuiltinException("no text") } }

    private fun policy(rules: String) =
        Rego(Builtins.of(swallow)).compile(mapOf(RegoFileName("p.rego") to RegoFile("package p\n$rules")))

    private val users = ValueSource(Value.of("alice" to Value.of("roles" to listOf("admin"), "bio" to "long")))

    @Test
    fun `a policy reads the input and a mounted document in parts`() {
        val query = policy("""roles := data.external.users[input.user].roles""").prepare("data.p.roles")
        val recorded = query.recorded(ValueSource(Value.of("user" to "alice", "unused" to 1)), Value.of("other" to 1), mapOf(listOf("external", "users") to users))
        assertEquals(Value.of(listOf("admin")), recorded.result.expressions.single().single())
        val paths = recorded.reads.compact().map { read -> read.root + read.path.joinToString("") { "." + (if (it is Str) it.value else it.toString()) } }
        assertTrue("input.user" in paths && "data.external.users.alice.roles.0" in paths) { "$paths" }
        assertTrue(paths.none { "bio" in it || "unused" in it }) { "$paths" }
    }

    @Test
    fun `the record has the parts of the output that the caller reads later`() {
        val recorded = policy("r := input.user").prepare("data.p.r").recorded(ValueSource(Value.of("user" to Value.of("name" to "alice"))))
        assertEquals(listOf(Str("alice")), recorded.reads.reads.filter { it.path.size == 2 }.map { it.value })
        assertEquals(false, recorded.result.expressions.single().single().deferred)
    }

    @Test
    fun `a failed source stops the query, even if a builtin catches the error`() {
        val source = Source { path -> if (path.isEmpty()) Node.Object { setOf(Str("a")) } else error("no connection") }
        for (rule in listOf("r if input.a", "r if not input.a", "r if not swallow(input)")) {
            val error = assertThrows(RegoException::class.java) { policy(rule).prepare("data.p.r").recorded(source) }
            assertEquals(RegoException.SOURCE, error.code, rule)
        }
    }

    @Test
    fun `a source cannot be at the path of a rule, of a package or of data`() {
        fun mount(vararg path: String, rules: String = "", data: Value = Obj.EMPTY) = assertThrows(IllegalArgumentException::class.java) {
            policy(rules).prepare("data.p").recorded(data = data, mounts = mapOf(path.toList() to users))
        }
        mount()
        mount("p")
        mount("p", "r", rules = "r := 1")
        mount("p", "r", "x", rules = "r := {}")
        mount("a", data = Value.of("a" to 1))
        mount("a", "b", data = Value.of("a" to Value.of("b" to 1)))
    }
}
