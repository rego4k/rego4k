package rego4k.caches

import rego4k.parser.grammar.Parser
import rego4k.parser.grammar.MetadataBlocks
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtin
import rego4k.builtins.Builtins
import rego4k.builtins.str
import rego4k.caches.lru.CacheStatistics
import rego4k.caches.lru.estimatedBytes
import rego4k.errors.RegoException
import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.values.Obj
import rego4k.values.Str
import java.time.Instant
import java.time.InstantSource
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors

class RegoCacheTest {
    /** A clock that a test moves. */
    private class TestClock : InstantSource {
        var now: Instant = Instant.EPOCH
        override fun instant() = now
    }

    private val hello = Builtins.of(Builtin.Pure("hello", 1) { args -> Str("hello ${args.str(0)}") })

    private fun modules(vararg sources: String) = sources.withIndex().associate { (i, source) -> RegoFileName("p$i.rego") to RegoFile(source) }

    private val policy = modules("package p\n\ngreeting := hello(\"bob\")\n")

    @Test
    fun `the same modules give the same compiled policy`() {
        val cache = RegoCache()
        val rego = Rego(hello, cache = cache)
        val first = rego.compile(policy)
        val second = rego.compile(modules("package p\n\ngreeting := hello(\"bob\")\n"))
        assertSame(first.compiled, second.compiled)
        assertEquals(Str("hello bob"), second.eval("data.p.greeting"))
        assertEquals(CacheStatistics(hits = 1, misses = 1, evictions = 0, entries = 1, bytes = first.compiled.estimatedBytes()), cache.statistics)
    }

    @Test
    fun `without a cache, each compile is new`() {
        val rego = Rego(hello)
        assertNotSame(rego.compile(policy).compiled, rego.compile(policy).compiled)
    }

    @Test
    fun `a change in a module or in the options gives a new compiled policy`() {
        val cache = RegoCache()
        val compiled = Rego(hello, cache = cache).compile(policy).compiled
        val changes = listOf(
            Rego(hello, cache = cache).compile(modules("package p\n\ngreeting := hello(\"alice\")\n")),
            Rego(hello, cache = cache).compile(mapOf(RegoFileName("other.rego") to policy.values.single())),
            Rego(hello, cache = cache).compile(policy + modules("package q\n", "package r\n")),
            Rego(hello, parser = Parser(metadataBlocks = MetadataBlocks.COMMENTS), cache = cache).compile(policy),
            Rego(hello + Builtin.Pure("bye", 1) { Str("bye") }, cache = cache).compile(policy),
            Rego(Builtins.of(Builtin.Pure("hello", Type.function(ScalarType.STRING, result = ScalarType.STRING)) { args -> Str(args.str(0)) }), cache = cache).compile(policy),
            Rego(Builtins.of(Builtin.Pure("hello", Type.function("name" to ScalarType.STRING, result = "greeting" to ScalarType.STRING)) { args -> Str(args.str(0)) }), cache = cache).compile(policy),
        )
        changes.forEach { assertNotSame(compiled, it.compiled) }
        assertEquals(changes.size + 1, cache.statistics.entries)
    }

    @Test
    fun `each Rego evaluates a shared policy with its own builtins`() {
        val cache = RegoCache()
        val shout = Builtins.of(Builtin.Pure("hello", 1) { args -> Str("HELLO ${args.str(0)}") })
        Rego(hello, cache = cache).compile(policy)
        assertEquals(Str("HELLO bob"), Rego(shout, cache = cache).compile(policy).eval("data.p.greeting"))
        assertEquals(1L, cache.statistics.hits)
    }

    @Test
    fun `two Regos share a policy only if the parser calls the same builtins`() {
        val cache = RegoCache()
        val annotated = modules("# METADATA\n# title: p\npackage p\n")
        val yaml = Builtin.Pure("yaml.unmarshal", 1) { Obj.of("title" to Str("first")) }
        val otherYaml = Builtin.Pure("yaml.unmarshal", 1) { Obj.of("title" to Str("second")) }
        val first = Rego(Builtins.of(yaml), cache = cache).compile(annotated).compiled
        assertSame(first, Rego(Builtins.of(yaml), cache = cache).compile(annotated).compiled)
        assertNotSame(first, Rego(Builtins.of(otherYaml), cache = cache).compile(annotated).compiled)

        val comments = Rego(Builtins.of(yaml), parser = Parser(Builtins.of(yaml), MetadataBlocks.COMMENTS), cache = cache).compile(annotated).compiled
        assertSame(comments, Rego(Builtins.of(otherYaml), parser = Parser(Builtins.of(otherYaml), MetadataBlocks.COMMENTS), cache = cache).compile(annotated).compiled)
    }

    @Test
    fun `the key holds the builtins that yaml unmarshal calls`() {
        val cache = RegoCache()
        val annotated = modules("# METADATA\n# title: p\npackage p\n")
        val yaml = Builtin.Pure("yaml.unmarshal", Type.anyFunction(1), calls = setOf("title")) { args -> Obj.of("title" to call("title", args[0])!!) }
        val title = Builtin.Pure("title", 1) { Str("first") }
        val otherTitle = Builtin.Pure("title", 1) { Str("second") }
        val first = Rego(Builtins.of(yaml, title), cache = cache).compile(annotated).compiled
        assertNotSame(first, Rego(Builtins.of(yaml, otherTitle), cache = cache).compile(annotated).compiled)
    }

    @Test
    fun `the cache evicts the policy with the earliest last use`() {
        val clock = TestClock()
        val cache = RegoCache(maxEntries = 2, clock = clock)
        val rego = Rego(hello, cache = cache)
        val a = modules("package a\n")
        val b = modules("package b\n")
        val aPolicy = rego.compile(a)
        clock.now = Instant.ofEpochSecond(1)
        rego.compile(b)
        clock.now = Instant.ofEpochSecond(2)
        aPolicy.eval("data.a")
        clock.now = Instant.ofEpochSecond(3)
        rego.compile(modules("package c\n"))
        assertEquals(1L, cache.statistics.evictions)

        rego.compile(a)
        assertEquals(CacheStatistics(hits = 1, misses = 3, evictions = 1, entries = 2, bytes = cache.statistics.bytes), cache.statistics)
        rego.compile(b)
        assertEquals(4L, cache.statistics.misses)
    }

    @Test
    fun `the time of a use orders the policies, and the earlier use is first at the same time`() {
        val clock = TestClock()
        val cache = RegoCache(maxEntries = 2, clock = clock)
        val rego = Rego(hello, cache = cache)
        val a = modules("package a\n")
        val b = modules("package b\n")
        clock.now = Instant.ofEpochSecond(5)
        rego.compile(a)
        clock.now = Instant.ofEpochSecond(1)
        rego.compile(b)
        clock.now = Instant.ofEpochSecond(6)
        rego.compile(modules("package c\n"))   // evicts b: its time is the earliest
        rego.compile(a)
        assertEquals(1L, cache.statistics.hits)

        rego.compile(b)                         // all uses are at 6 now: evicts c, the earliest use
        rego.compile(a)
        rego.compile(modules("package d\n"))   // evicts b
        rego.compile(a)
        assertEquals(CacheStatistics(hits = 3, misses = 5, evictions = 3, entries = 2, bytes = cache.statistics.bytes), cache.statistics)
        rego.compile(modules("package d\n"))   // d is in the cache: the cache evicted the earlier use, not the new policy
        assertEquals(4L, cache.statistics.hits)
    }

    @Test
    fun `the use of an evicted policy does not change the cache`() {
        val cache = RegoCache(maxEntries = 1)
        val rego = Rego(hello, cache = cache)
        val evicted = rego.compile(policy)
        rego.compile(modules("package q\n"))
        assertEquals(Str("hello bob"), evicted.eval("data.p.greeting"))
        rego.compile(modules("package q\n"))
        assertEquals(CacheStatistics(hits = 1, misses = 2, evictions = 1, entries = 1, bytes = cache.statistics.bytes), cache.statistics)
    }

    @Test
    fun `a compile that gets a policy is a use`() {
        val clock = TestClock()
        val cache = RegoCache(maxEntries = 2, clock = clock)
        val rego = Rego(hello, cache = cache)
        val a = modules("package a\n")
        rego.compile(a)
        clock.now = Instant.ofEpochSecond(1)
        rego.compile(modules("package b\n"))
        clock.now = Instant.ofEpochSecond(2)
        rego.compile(a)
        rego.compile(modules("package c\n"))
        rego.compile(a)
        assertEquals(CacheStatistics(hits = 2, misses = 3, evictions = 1, entries = 2, bytes = cache.statistics.bytes), cache.statistics)
    }

    @Test
    fun `the cache keeps the estimated size under its limit`() {
        val rego = Rego(hello)
        val bytes = rego.compile(policy).compiled.estimatedBytes()
        val cache = RegoCache(maxBytes = 2 * bytes)
        val cached = Rego(hello, cache = cache)
        cached.compile(policy)
        cached.compile(modules("package p\n\ngreeting := hello(\"eve\")\n"))
        assertEquals(CacheStatistics(hits = 0, misses = 2, evictions = 0, entries = 2, bytes = 2 * bytes), cache.statistics)
        cached.compile(modules("package p\n\ngreeting := hello(\"joe\")\n"))
        assertEquals(CacheStatistics(hits = 0, misses = 3, evictions = 1, entries = 2, bytes = 2 * bytes), cache.statistics)
    }

    @Test
    fun `a policy larger than the limit works, and the cache does not keep it`() {
        val cache = RegoCache(maxBytes = 1)
        assertEquals(Str("hello bob"), Rego(hello, cache = cache).compile(policy).eval("data.p.greeting"))
        assertEquals(CacheStatistics(hits = 0, misses = 1, evictions = 1, entries = 0, bytes = 0), cache.statistics)
    }

    @Test
    fun `the cache does not keep an error`() {
        val cache = RegoCache()
        val rego = Rego(hello, cache = cache)
        val wrong = modules("package p\n\ngreeting := goodbye(\"bob\")\n")
        repeat(2) { assertThrows<RegoException> { rego.compile(wrong) } }
        assertEquals(CacheStatistics(hits = 0, misses = 2, evictions = 0, entries = 0, bytes = 0), cache.statistics)
    }

    @Test
    fun `many threads compile the same modules one time`() {
        val cache = RegoCache()
        val rego = Rego(hello, cache = cache)
        val threads = 16
        val start = CyclicBarrier(threads)
        val pool = Executors.newFixedThreadPool(threads)
        try {
            val policies = (1..threads).map { pool.submit<Rego.Policy> { start.await(); rego.compile(policy) } }.map { it.get() }
            policies.forEach { assertSame(policies.first().compiled, it.compiled) }
        } finally {
            pool.shutdown()
        }
        assertEquals(CacheStatistics(hits = threads - 1L, misses = 1, evictions = 0, entries = 1, bytes = cache.statistics.bytes), cache.statistics)
    }

    @Test
    fun `the global cache is one cache`() {
        assertSame(RegoCache.global, RegoCache.global)
    }
}
