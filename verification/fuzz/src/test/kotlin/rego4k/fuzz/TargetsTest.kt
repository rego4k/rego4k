package rego4k.fuzz

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import rego4k.fuzz.comparison.Json
import rego4k.fuzz.generation.Expr
import rego4k.fuzz.generation.Module
import rego4k.fuzz.generation.Program
import rego4k.fuzz.generation.Rule
import rego4k.fuzz.partial.residualText
import rego4k.fuzz.rounds.Indexes
import rego4k.fuzz.rounds.round
import rego4k.fuzz.shaking.withOtherUnreachableCode
import java.io.File

/** Tests of the targets. Some need the opa binary in `OPA_BIN` or in `.bench-tools/opa`. Without the binary, they do not run. */
class TargetsTest {
    private val opa = File(System.getenv("OPA_BIN") ?: "../../.bench-tools/opa")

    private val targets by lazy {
        assumeTrue(opa.canExecute(), "no opa binary")
        targets(Tools(opa, File("unused"), slow = false)).filter { it.seeded }
    }

    @Test
    fun `the names of the cases of all the targets are different, because the gate finds a difference by its name`() {
        val names = targets.flatMap { target -> (0 until 20).flatMap { target.cases(1, it) }.map { it.name } }
        assertEquals(names.distinct(), names)
    }

    @Test
    fun `a target makes the same cases from the same seed, and examines most of them`() {
        for (target in targets) {
            assertEquals(target.cases(5, 3).map { it.text }, target.cases(5, 3).map { it.text }, target.name)
            val round = target.round(20261205, Indexes(count = 40), workers = 2)
            assertTrue(round.skipped.values.sum() < round.examined / 2, "${target.name} skips too many cases: ${round.skipped}")
        }
    }

    @Test
    fun `unreachable code is the code that the query does not name`() {
        val rules = listOf(Rule("r0 := r1", null), Rule("r1 := 1", null), Rule("r2 := 2", listOf(Expr.Text("r0"))))
        val program = Program(listOf(Module("p", emptyList(), rules)), listOf(Expr.Text("data.p.r0")), emptyList(), null, "{\"d\":{\"a\":1},\"p\":{}}")
        val changed = withOtherUnreachableCode(program)
        val module = changed.modules.first().render { it }
        assertTrue("r0 := r1\n" in module && "r1 := 1\n" in module && "r2 := \"changed\"" in module, module)
        assertEquals(Json.Text("changed"), (Json.parse(changed.data) as Json.Object)["d"])
    }

    @Test
    fun `the text of a residual query is Rego`() {
        fun ref(vararg path: String) = path.drop(1).joinToString("", """{"type":"ref","value":[{"type":"var","value":"${path[0]}"}""", "]}") { ""","type":"string","value":"$it"}""".replaceFirst(",\"type", ",{\"type") }
        val equal = """{"index":0,"terms":[${ref("eq")},${ref("input", "a b", "c")},{"type":"string","value":"x"}]}"""
        val negated = """{"index":1,"negated":true,"terms":${ref("data", "partial", "p", "r")},"with":[{"target":${ref("input")},"value":{"type":"set","value":[]}}]}"""
        val module = """{"package":{"path":[{"type":"var","value":"data"},{"type":"string","value":"partial"},{"type":"string","value":"p"}]},
            "rules":[{"head":{"ref":[{"type":"var","value":"r"}],"key":{"type":"var","value":"__local0__"}},"body":[$equal]}]}"""
        assertEquals(
            listOf(
                "package partial.p\n\nr contains _ if { input[\"a b\"].c = \"x\" }\n",
                "package fuzz_residual\n\nr contains out if { input[\"a b\"].c = \"x\"; not data.partial.p.r with input as set() }\n",
            ),
            residualText(listOf(Json.parse("[$equal,$negated]")), listOf(Json.parse(module)), "out"),
        )
    }
}
