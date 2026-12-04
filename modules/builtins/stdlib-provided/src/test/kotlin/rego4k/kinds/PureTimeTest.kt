package rego4k.kinds

import rego4k.Rego
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.assertThrows
import rego4k.builtins.Builtins
import rego4k.encodings.JsonReader
import rego4k.errors.RegoException
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.values.*
import java.io.File
import rego4k.re2.Re2Engine

/**
 * The pure `time.*` builtins know only UTC and the fixed offsets of a timestamp text. Thus their results do not depend on
 * the time zone of the host. The tests compare them with OPA in different time zones (`TZ`). They need the opa binary
 * in `OPA_BIN` or in `.bench-tools/opa`. Without it, these tests do not run.
 */
class PureTimeTest {
    private val opa = File(System.getenv("OPA_BIN") ?: "../../../.bench-tools/opa")
    private val pure = Rego(Builtins.stdlib.pure(Re2Engine), pure = true).compile(emptyMap())
    private val provided = Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided).compile(emptyMap())

    /** Calls of the pure builtins that do not need the time zone data. */
    private val calls = listOf(
        """time.parse_ns("2006-01-02T15:04:05Z07:00", "2026-03-29T01:30:00+02:00")""",
        """time.parse_ns("2006-01-02 15:04:05 -0700", "2026-10-25 02:30:00 -0130")""",
        """time.parse_ns("2006-01-02 15:04 MST -0700", "2026-10-25 02:30 EST -0500")""",
        """time.parse_ns("RFC1123", "Sun, 25 Oct 2026 02:30:00 UTC")""",
        """time.parse_ns("RFC3339", "2026-10-25T02:30:00Z")""",
        """time.parse_rfc3339_ns("2026-07-01T12:00:00.5-07:00")""",
        """time.parse_duration_ns("1h30m")""",
        """time.date(1792895400000000000)""",
        """time.clock([1792895400000000000, "UTC"])""",
        """time.weekday([1792895400000000000, ""])""",
        """time.format(1792895400000000000)""",
        """time.format([1792895400000000000, "UTC", "Mon Jan _2 15:04:05 MST 2006 -0700"])""",
        """time.add_date(1792895400000000000, 0, 1, 30)""",
        """time.diff(1792895400000000000, [1774745400000000000, "UTC"])""",
    )

    private val zones = listOf("UTC", "America/New_York", "Asia/Kolkata", "Pacific/Chatham", "Europe/London")

    /** The value of `x := [calls]` in OPA, with the time zone [tz] of the host. */
    private fun opaValue(tz: String, query: String): Value? {
        val process = ProcessBuilder(opa.absolutePath, "eval", "--strict-builtin-errors", "-f", "json", query)
            .redirectError(ProcessBuilder.Redirect.DISCARD).apply { environment()["TZ"] = tz }.start()
        val output = JsonReader.parse(process.inputStream.readAllBytes().toString(Charsets.UTF_8)) as Obj
        process.waitFor()
        val result = output["result"] as Arr? ?: return null
        return ((result.items.single() as Obj)["bindings"] as Obj)["x"]
    }

    @TestFactory
    fun `the pure time builtins give OPA's results in each time zone of the host`(): List<DynamicTest> {
        assumeTrue(opa.canExecute(), "no opa binary")
        val query = "x := [${calls.joinToString(", ")}]"
        val expected = pure.query(query, strictBuiltinErrors = true).single()["x"]
        return zones.map { tz -> DynamicTest.dynamicTest(tz) { assertEquals(opaValue(tz, query), expected) } }
    }

    /** OPA looks for a zone abbreviation in the zone of the host. Thus the pure builtin rejects it. */
    @Test
    fun `a zone abbreviation needs the time zone data, because OPA's result depends on the host`() {
        val call = """time.parse_ns("RFC1123", "Sun, 25 Oct 2026 02:30:00 EST")"""
        assumeTrue(opa.canExecute(), "no opa binary")
        assertNotEquals(opaValue("UTC", "x := $call"), opaValue("America/New_York", "x := $call"))
        assertEquals(opaValue("UTC", "x := $call"), provided.eval(call))
        assertEquals("time.parse_ns: zone abbreviation \"EST\" needs the time zone data: add Builtins.stdlib.provided", pureError(call))
    }

    private fun pureError(call: String): String? =
        assertThrows<RegoException> { pure.query("x := $call", strictBuiltinErrors = true) }.message

    @Test
    fun `a named zone needs the time zone data`() {
        assertEquals("time.date: time zone \"Europe/Paris\" needs the time zone data: add Builtins.stdlib.provided", pureError("""time.date([0, "Europe/Paris"])"""))
        assertEquals("time.format: time zone \"Local\" needs the time zone data: add Builtins.stdlib.provided", pureError("""time.format([0, "Local"])"""))
        assertEquals("time.diff: time zone \"EST\" needs the time zone data: add Builtins.stdlib.provided", pureError("""time.diff(0, [0, "EST"])"""))
        assertEquals(Arr(listOf(Num(1970), Num(1), Num(1))), provided.eval("""time.date([0, "Europe/Paris"])"""))
    }
}
