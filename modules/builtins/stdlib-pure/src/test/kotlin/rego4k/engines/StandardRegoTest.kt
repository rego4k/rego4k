package rego4k.engines

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.caches.RegoCache
import rego4k.compile
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.stdlib.regex.JavaRegexEngine

class StandardRegoTest {
    @Test
    fun `the standard engine has the pure builtins of OPA's standard library`() {
        val policy = Rego.standard(JavaRegexEngine).compile(RegoFileName("p.rego") to RegoFile("package p\n\ngreeting := upper(input.name)\n"))
        assertEquals(Str("ALICE"), policy.eval("data.p.greeting", Obj.of("name" to Str("alice"))))
    }

    @Test
    fun `each call gives a new engine, with the cache that it gets`() {
        assertNotSame(Rego.standard(JavaRegexEngine), Rego.standard(JavaRegexEngine))
        val cache = RegoCache()
        assertSame(cache, Rego.standard(JavaRegexEngine, cache = cache).cache)
    }
}
