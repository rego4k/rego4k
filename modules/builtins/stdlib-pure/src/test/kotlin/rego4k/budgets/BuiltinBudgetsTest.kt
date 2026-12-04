package rego4k.budgets

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.errors.RegoException
import rego4k.stdlib.regex.JavaRegexEngine
import rego4k.stdlib.stdlib
import rego4k.values.Num
import rego4k.values.Str
import kotlin.time.Duration.Companion.milliseconds

/**
 * Each builtin that can make a large value from small arguments spends the steps of the value before it makes it.
 * Without this, each query below would use all the memory of the JVM before the budget stops it.
 */
class BuiltinBudgetsTest {
    private val rego = Rego(Builtins.Pure.stdlib(JavaRegexEngine), budget = Budget(steps = 1_000_000))

    private val policy = rego.compile(emptyMap())

    @ParameterizedTest
    @ValueSource(
        strings = [
            "numbers.range(1, 1000000000000)",
            "numbers.range_step(1000000000000, 1, 2)",
            "net.cidr_expand(\"::/0\")",
            "replace(concat(\"\", [\"a\" | numbers.range(1, 1000)[_]]), \"a\", concat(\"\", [\"b\" | numbers.range(1, 1000)[_]]))",
            "strings.replace_n({\"a\": concat(\"\", [\"b\" | numbers.range(1, 1000)[_]])}, concat(\"\", [\"a\" | numbers.range(1, 1000)[_]]))",
            "sprintf(concat(\"\", [\"%999999d\" | numbers.range(1, 100)[_]]), [1 | numbers.range(1, 100)[_]])",
            "json.marshal_with_options([[[[[[[[[[1]]]]]]]]]], {\"indent\": concat(\"\", [\" \" | numbers.range(1, 100000)[_]])})",
            "[x | walk(json.unmarshal(concat(\"\", array.concat([\"[\" | numbers.range(1, 3000)[_]], [\"]\" | numbers.range(1, 3000)[_]]))), x)]",
            "[array.concat(xs, xs) | xs := numbers.range(1, 1000); numbers.range(1, 1000)[_]]",
        ],
    )
    fun `a builtin with a large result stops at the steps of the budget`(query: String) {
        val error = assertThrows<RegoException> { policy.query(query) }
        assertEquals(BudgetMeter.CANCEL, error.code)
    }

    @Test
    fun `test sleep ends at the time of the budget`() {
        val start = System.nanoTime()
        val error = assertThrows<RegoException> { Rego(Builtins.Pure.stdlib(JavaRegexEngine), budget = Budget(time = 200.milliseconds)).compile(emptyMap()).query("test.sleep(\"1h\")") }
        assertEquals(BudgetMeter.CANCEL, error.code)
        assertTrue(System.nanoTime() - start < 10_000_000_000L)
    }

    @Test
    fun `a small result is in the budget`() {
        assertEquals(Num(1000), policy.eval("count(numbers.range(1, 1000))"))
        assertEquals(Str("xbbx"), policy.eval("replace(\"xax\", \"a\", \"bb\")"))
        assertEquals(Str("  1"), policy.eval("sprintf(\"%3d\", [1])"))
    }
}
