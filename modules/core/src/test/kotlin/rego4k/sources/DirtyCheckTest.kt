package rego4k.sources

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.builtins.Builtin
import rego4k.builtins.Builtins
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.sources.reads.DirtyCheck
import rego4k.sources.reads.Read
import rego4k.sources.reads.digests
import rego4k.values.*

/** A decision is dirty only if a value that the policy read changes. */
class DirtyCheckTest {
    private val check = DirtyCheck()
    /** `==`, `count` and `>`: core has no builtins. */
    private val rego = Rego(Builtins.of(
        Builtin.Pure("equal", 2) { args -> Bool(args[0] == args[1]) },
        Builtin.Pure("count", 1) { args -> Num((args[0] as Obj).size) },
        Builtin.Pure("gt", 2) { args -> Bool(args[0] > args[1]) },
    ))
    private val policy = rego.compile(mapOf(RegoFileName("p.rego") to RegoFile("""
        package p
        allow if { input.user.role == "admin"; count(input.user.groups) > 0; not input.blocked }
    """.trimIndent())))

    private val input = Value.of("user" to Value.of("role" to "admin", "groups" to Value.of("a" to 1), "bio" to "x"), "blocked" to false)

    private fun reads(): List<Read> = policy.prepare("data.p.allow").recorded(ValueSource(input)).reads.compact()

    private fun dirtyWith(vararg change: Pair<List<String>, Value?>): Boolean {
        val changed = change.fold(input) { document, (path, value) -> set(document, path, value) }
        return check.dirty(reads(), sources(ValueSource(changed)))
    }

    private fun set(obj: Obj, path: List<String>, value: Value?): Obj = if (path.size == 1) {
        if (value == null) obj.without(Str(path[0])) else obj.with(Str(path[0]), value)
    } else obj.with(Str(path[0]), set(obj[path[0]] as Obj, path.drop(1), value))

    /** The sources of the documents: the [input], and the empty data of the evaluation. */
    private fun sources(input: Source) = mapOf("input" to input, "data" to ValueSource(Obj.EMPTY))

    @Test
    fun `a change of a value that the policy did not read leaves the decision clean`() {
        assertFalse(dirtyWith(listOf("user", "bio") to Str("y")))
        assertFalse(dirtyWith(listOf("user", "groups", "a") to Num(2)))
        assertFalse(dirtyWith(listOf("other") to Num(1)))
    }

    @Test
    fun `a change of a value, a size or an absence that the policy read makes the decision dirty`() {
        assertTrue(dirtyWith(listOf("user", "role") to Str("dev")))
        assertTrue(dirtyWith(listOf("user", "groups", "b") to Num(2)))
        assertTrue(dirtyWith(listOf("blocked") to Bool.TRUE))
        assertTrue(dirtyWith(listOf("user") to Str("alice")))
        assertTrue(dirtyWith(listOf("user", "role") to null))
    }

    @Test
    fun `the first phase finds the reads that a change can affect, without a read`() {
        fun affected(vararg path: String) = check.affected(reads(), listOf("input" to path.map(::Str)))
        assertTrue(affected("user", "role"))
        assertTrue(affected("user"))
        assertTrue(affected("blocked"))
        assertTrue(affected("user", "groups", "b"))
        assertFalse(affected("user", "bio"))
        assertFalse(affected("user", "groups", "a", "x"))
        assertFalse(check.affected(reads(), listOf("data" to listOf(Str("user")))))
    }

    @Test
    fun `a record with digests gives the same answers`() {
        val digest = { v: Value -> Str(v.hashCode().toString()) }
        val reads = reads().digests(digest)
        assertFalse(check.dirty(reads, sources(ValueSource(input)), digest))
        assertTrue(check.dirty(reads, sources(ValueSource(set(input, listOf("user", "role"), Str("dev")))), digest))
    }
}
