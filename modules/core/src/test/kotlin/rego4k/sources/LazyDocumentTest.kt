package rego4k.sources

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.errors.RegoException
import rego4k.sources.lazies.LazyDocument
import rego4k.sources.lazies.OverriddenObj
import rego4k.sources.reads.ReadRecord
import rego4k.values.*

/** A lazy document reads only what its caller reads, and records it. */
class LazyDocumentTest {
    private val user = Value.of("name" to "alice", "roles" to listOf("admin", "dev"), "address" to Value.of("city" to "Paris"))
    private val record = ReadRecord()
    private val document = LazyDocument(ValueSource(Value.of("user" to user, "flag" to false)), "input", record)
    private val lazyUser get() = (document.value as Obj)["user"] as Obj

    /** The reads as text, for example `user.name:VALUE`, without the type of the root. */
    private fun reads(of: ReadRecord = record): List<String> =
        of.compact().filter { it.path.isNotEmpty() }.map { read -> read.path.joinToString(".") { if (it is Str) it.value else it.toString() } + ":" + read.aspect }

    @Test
    fun `a read of one key records the key, and an absent key is absent`() {
        assertEquals(Str("alice"), lazyUser["name"])
        assertNull(lazyUser["token"])
        assertEquals(listOf("user.name:VALUE", "user.token:ABSENT"), reads())
    }

    @Test
    fun `the size, the keys and the items of a collection have their own reads`() {
        assertEquals(3, lazyUser.size)
        assertEquals(listOf("user:TYPE", "user:SIZE"), reads())
        assertEquals(setOf(Str("address"), Str("name"), Str("roles")), lazyUser.keys)
        assertEquals(Str("dev"), (lazyUser["roles"] as Arr)[1])
        assertEquals(listOf("user:KEYS", "user.roles:TYPE", "user.roles.1:VALUE"), reads())
    }

    @Test
    fun `a read holds the value that it gave`() {
        lazyUser.keys
        lazyUser["name"]
        lazyUser["token"]
        val values = record.reads.filter { it.path.size > 0 }.map { it.value }
        assertEquals(listOf(Str("object"), SetV.of(Str("address"), Str("name"), Str("roles")), Str("alice"), null), values)
    }

    @Test
    fun `an absent child does not show the type of its parent`() {
        lazyUser["token"]
        assertEquals(listOf("user:TYPE", "user.token:ABSENT"), reads())
    }

    @Test
    fun `each public member of an object gives the same result for a lazy object`() {
        for (lazy in listOf(lazyUser, OverriddenObj(lazyUser, emptyMap()))) {
            assertEquals(user, lazy)
            assertEquals(lazy, user)
            assertEquals(user.hashCode(), lazy.hashCode())
            assertEquals(user.toString(), lazy.toString())
            assertEquals(user.toKotlin(), lazy.toKotlin())
            assertEquals(user.size, lazy.size)
            assertEquals(user.keys, lazy.keys)
            assertEquals(user.entries.map { it.key to it.value }, lazy.entries.map { it.key to it.value })
            assertTrue(Str("name") in lazy)
            assertFalse(Str("token") in lazy)
            assertFalse(lazy.isEmpty())
            assertEquals(user.with(Str("name"), Null), lazy.with(Str("name"), Null))
            assertEquals(user.without(Str("name")), lazy.without(Str("name")))
            assertEquals(user.with(Str("a"), Null).without(Str("a")), lazy.with(Str("a"), Null).without(Str("a")))
            assertEquals(user.without(Str("name")).with(Str("name"), Null), lazy.without(Str("name")).with(Str("name"), Null))
        }
    }

    @Test
    fun `an override does not read the value that it replaces`() {
        assertEquals(Str("bob"), lazyUser.with(Str("name"), Str("bob"))["name"])
        assertEquals(listOf("user:TYPE"), reads())
    }

    @Test
    fun `a document calls the source one time for each node`() {
        var calls = 0
        val source = ValueSource(user)
        val value = LazyDocument({ calls++; source.node(it) }, "input").value as Obj
        repeat(3) { value["name"] }
        assertEquals(2, calls)
    }

    @Test
    fun `an error of the source stops each later read, and the document keeps it`() {
        val failing = LazyDocument({ path -> if (path.isEmpty()) Node.Object { setOf(Str("a")) } else error("no connection") }, "data", prefix = listOf(Str("users")))
        val value = failing.value as Obj
        val error = assertThrows(RegoException::class.java) { value["a"] }
        assertEquals("""source_error: data["users"]["a"]: no connection""", error.fullMessage)
        assertEquals(error, assertThrows(RegoException::class.java) { value["b"] })
        assertEquals(error, failing.failure)
    }

    @Test
    fun `a key with no value is an error of the source`() {
        val source = Source { path -> if (path.isEmpty()) Node.Object { setOf(Str("a")) } else Node.Absent }
        val value = LazyDocument(source, "input").value as Obj
        assertThrows(RegoException::class.java) { value.entries.map { it.value } }
    }

    @Test
    fun `a policy reads only what it needs, and a function does not read its args in full`() {
        val policy = Rego().compile(mapOf(RegoFileName("p.rego") to RegoFile("""
            package p
            name(u) := u.name
            twice := [name(input.user), name(input.user)]
        """.trimIndent())))
        assertEquals(Value.of(listOf("alice", "alice")), policy.eval("data.p.twice", document.value))
        assertEquals(listOf("user.name:VALUE"), reads())
    }

    @Test
    fun `a string in the input cannot name a lazy arg in the cache of functions`() {
        val policy = Rego().compile(mapOf(RegoFileName("p.rego") to RegoFile("package p\nf(x) := x\nr := [f(input.user), f(input.name), f(input.user)]")))
        val input = Value.of("user" to user, "name" to "\u0000lazy-0")
        val result = policy.eval("data.p.r", LazyDocument(ValueSource(input), "input").value) as Arr
        assertEquals(Arr(user, Str("\u0000lazy-0"), user), result)
    }
}
