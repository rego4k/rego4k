package rego4k.re2

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.stdlib.stdlib
import rego4k.values.*
import java.time.Duration

/**
 * RE2 matches in linear time. `java.util.regex` backtracks: it does not finish this match in 60 s. OPA takes 10 ms.
 * The limit is 10 s, so that a slow or busy machine does not fail the test.
 */
class LinearTimeTest {
    @Test
    fun `a pattern that backtracks in java util regex finishes in less than 10 s`() {
        val policy = Rego(Builtins.stdlib.pure(Re2Engine)).compile(emptyMap())
        val input = Obj.of("text" to Str("a".repeat(52) + "b"))
        assertTimeoutPreemptively(Duration.ofSeconds(10)) {
            assertEquals(Bool.FALSE, policy.eval("regex.match(`^(.*a){12}$`, input.text)", input))
        }
    }
}
