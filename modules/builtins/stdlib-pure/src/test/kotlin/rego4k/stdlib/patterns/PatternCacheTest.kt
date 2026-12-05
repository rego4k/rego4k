package rego4k.stdlib.patterns

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

/** OPA kept each regex and each glob for ever, so its memory grew with the patterns of the inputs (#6828, #9087). */
class PatternCacheTest {
    private val cache = PatternCache<Int, Any>()

    @Test
    fun `the cache keeps a limited number of patterns`() {
        repeat(1000) { pattern -> cache.getOrCompile(pattern) { Any() } }
        assertEquals(PatternCache.MAX_SIZE, cache.size)
    }

    @Test
    fun `the cache compiles a pattern one time`() {
        val compiled = cache.getOrCompile(1) { Any() }
        assertSame(compiled, cache.getOrCompile(1) { Any() })
    }
}
