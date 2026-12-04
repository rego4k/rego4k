package rego4k

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import rego4k.builtins.Builtins
import rego4k.stdlib.stdlib
import rego4k.values.*
import rego4k.stdlib.regex.JavaRegexEngine

/** `sprintf` cases that are not in the OPA suite. The expected values are the output of Go's `fmt`. */
class SprintfTest {
    private fun sprintf(format: String, arg: String): String {
        val out = Rego(Builtins.stdlib.pure(JavaRegexEngine)).compile(emptyMap()).eval("sprintf(\"$format\", [$arg])")
        return (out as Str).value
    }

    @ParameterizedTest(name = "sprintf(\"{0}\", [{1}]) = \"{2}\"")
    @CsvSource(
        delimiter = '|', ignoreLeadingAndTrailingWhitespace = false,
        textBlock = """
%#g|1.0|1.00000
%#g|0.0|0.00000
%#g|-1.0|-1.00000
%#g|1.5|1.50000
%#.3g|1.0|1.00
%#g|1e-7|1.00000e-07
%#g|123456789.0|1.23456789e+08
%#.0f|3.0|3.
%#.0e|3.0|3.e+00
%#.2f|3.0|3.00
%#+g|2.0|+2.00000
%g|1.0|1
%.0f|3.0|3""",
    )
    fun `alternate form for floats`(format: String, arg: String, expected: String) =
        assertEquals(expected, sprintf(format, arg))
}
