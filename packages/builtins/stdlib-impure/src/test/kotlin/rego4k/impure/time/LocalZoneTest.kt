package rego4k.impure.time

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.encodings.JsonReader
import rego4k.impure.impure
import rego4k.stdlib.stdlib
import rego4k.values.*
import java.io.File
import java.util.TimeZone

/**
 * Go's `time.Parse` looks for a zone abbreviation in the zone of the host (`TZ`), and `"Local"` is that zone. rego4k
 * uses the zone of the JVM. The tests compare rego4k with OPA in different zones. They need the opa binary in `OPA_BIN`
 * or in `.bench-tools/opa`. Without it, these tests do not run.
 */
class LocalZoneTest {
    private val opa = File(System.getenv("OPA_BIN") ?: "../../../.bench-tools/opa")
    private val rego = Rego(Builtins.stdlib + Builtins.impure).compile(emptyMap())

    /** Abbreviations of the standard time and the summer time of each zone, an abbreviation of no zone, and `LMT`. */
    private val values = listOf(
        "2026-01-01 EST", "2026-07-01 EDT", "2026-07-01 EST", "2026-01-01 BST", "2026-07-01 GMT", "2026-01-01 AEDT",
        "2026-07-01 AEDT", "2026-04-05 AEDT", "2026-04-05 AEST", "2026-01-01 GMT+3", "2026-01-01 XYZ", "1800-01-01 LMT",
    )

    private val query = """x := [[time.parse_ns("2006-01-02 MST", v) | some v in ${values.joinToString(", ", "[", "]") { "\"$it\"" }}],
        |time.format([1782864000000000000, "Local", "2006-01-02 15:04 MST -0700"]), time.date([0, "Local"])]""".trimMargin()

    private val zones = listOf("UTC", "America/New_York", "Australia/Sydney", "Europe/London")

    /** The value of `x` in OPA, with the zone [tz] of the host. */
    private fun opaValue(tz: String): Value? {
        val process = ProcessBuilder(opa.absolutePath, "eval", "--strict-builtin-errors", "-f", "json", query)
            .redirectError(ProcessBuilder.Redirect.DISCARD).apply { environment()["TZ"] = tz }.start()
        val output = JsonReader.parse(process.inputStream.readAllBytes().toString(Charsets.UTF_8)) as Obj
        process.waitFor()
        return (((output["result"] as Arr).items.single() as Obj)["bindings"] as Obj)["x"]
    }

    /** The value of `x` in rego4k, with the zone [tz] of the JVM. */
    private fun regoValue(tz: String): Value? {
        val jvmZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(tz))
        try {
            return rego.query(query, strictBuiltinErrors = true).single()["x"]
        } finally {
            TimeZone.setDefault(jvmZone)
        }
    }

    @TestFactory
    fun `the zone abbreviations and Local come from the zone of the host`(): List<DynamicTest> {
        assumeTrue(opa.canExecute(), "no opa binary")
        return zones.map { tz -> DynamicTest.dynamicTest(tz) { assertEquals(opaValue(tz), regoValue(tz)) } }
    }
}
