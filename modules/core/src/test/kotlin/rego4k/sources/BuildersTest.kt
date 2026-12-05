package rego4k.sources

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.builtins.Builtin
import rego4k.builtins.Builtins
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.sources.builders.FieldsSource
import rego4k.sources.builders.ObjectSource
import rego4k.values.*
import java.math.BigDecimal

/** A builder fetches the value of a key only when the policy reads the key. */
class BuildersTest {
    private class User(val name: String, val age: BigDecimal, val admin: Boolean, val nickname: String?, val managerId: String?)

    private val fetched = ArrayList<String>()
    private val users = mapOf("bob" to User("bob", BigDecimal(40), true, null, null))

    private inner class Users : ObjectSource<User>() {
        val name by str(User::name)
        val age by num(User::age)
        val admin by bool(User::admin)
        val nickname by str(User::nickname)
        val manager by obj({ it.managerId?.let { id -> fetched += id; users.getValue(id) } }, this)
        val tags by value { Value.of(listOf("a")) }
    }

    /** `count` and `+` for objects and numbers: core has no builtins. */
    private val rego = Rego(Builtins.of(
        Builtin.Pure("count", 1) { args -> Num((args[0] as Obj).size) },
        Builtin.Pure("plus", 2) { args -> Num((args[0] as Num).value + (args[1] as Num).value) },
    ))

    private val policy = rego.compile(mapOf(RegoFileName("p.rego") to RegoFile("""
        package p
        names := [input.name, input.manager.name]
        keys := count(input)
    """.trimIndent())))

    @Test
    fun `an object source fetches a key only when the policy reads it`() {
        val users = Users()
        val alice = User("alice", BigDecimal(30), false, "al", "bob")
        assertEquals(Num(6), policy.prepare("data.p.keys").recorded(users.of(alice)).result.expressions.single().single())
        assertEquals(emptyList<String>(), fetched)
        assertEquals(Value.of(listOf("alice", "bob")), policy.prepare("data.p.names").recorded(users.of(alice)).result.expressions.single().single())
        assertEquals(listOf("bob"), fetched)
        val bob = policy.eval("input", LazyDocumentFor(users.of(this.users.getValue("bob"))))
        assertEquals(Value.of("name" to "bob", "age" to 40, "admin" to true, "nickname" to null, "manager" to null, "tags" to listOf("a")), bob)
    }

    @Test
    fun `a fields source makes the source of a key one time`() {
        var made = 0
        val source = FieldsSource(mapOf("a" to { made++; ValueSource(Value.of("b" to 1, "c" to 2)) }))
        assertEquals(Num(3), rego.compile(mapOf(RegoFileName("p.rego") to RegoFile("package p\nr := input.a.b + input.a.c"))).prepare("data.p.r").recorded(source).result.expressions.single().single())
        assertEquals(1, made)
        assertEquals(Node.Absent, source.node(listOf(Str("x"))))
        assertEquals(Node.Absent, source.node(listOf(Num(1))))
    }

    @Suppress("TestFunctionName")
    private fun LazyDocumentFor(source: Source): Value? = rego4k.sources.lazies.LazyDocument(source, "input").value
}
