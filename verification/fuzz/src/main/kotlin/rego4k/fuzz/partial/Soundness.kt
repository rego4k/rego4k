package rego4k.fuzz.partial

import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.errors.RegoException
import rego4k.fuzz.FuzzCase
import rego4k.fuzz.PolicyCase
import rego4k.fuzz.PolicyFault
import rego4k.fuzz.PolicyTarget
import rego4k.fuzz.comparison.Json
import rego4k.fuzz.comparison.Outcome
import rego4k.fuzz.comparison.differenceOf
import rego4k.fuzz.engines.OpaEval
import rego4k.fuzz.engines.REGO
import rego4k.fuzz.engines.outcome
import rego4k.fuzz.generation.Expr
import rego4k.fuzz.generation.Programs
import rego4k.fuzz.targets.Examiner
import rego4k.fuzz.targets.Verdict
import rego4k.values.SetV
import rego4k.values.Value
import java.io.File

/**
 * A partial evaluation keeps the meaning of the query: if the unknown documents have their values, the residual queries
 * and the support modules give the result of a normal evaluation. This property does not depend on the form of the
 * residual queries, so it finds faults that a comparison with OPA cannot find.
 *
 * rego4k copies the residual queries of OPA, even when OPA loses the meaning of the query. Thus a fault says whether OPA
 * gives the same residual queries. If OPA gives others, rego4k is wrong.
 */
class Soundness(private val programs: Programs, private val opa: File) : PolicyTarget {
    override val name = "partial/soundness"
    override val code = listOf("rego4k.partial")
    override val gateCount = 1500

    override fun cases(seed: Long, index: Int): List<PolicyCase> {
        val program = programs.partial(seed, index)
        val output = Expr.Unification(OUTPUT, program.queryVars.joinToString(", ", "[", "]"))
        return listOf(PolicyCase.of("g$seed-$index/soundness", program.copy(query = program.query + output)))
    }

    override fun smaller(case: PolicyCase) = simplerUnknowns(case) + super.smaller(case).filter { OUTPUT in it.case.query }

    override fun examiner() = object : Examiner<PolicyCase> {
        private val oracle = OpaEval(opa)

        override fun examine(case: PolicyCase) = verdict(case.case, oracle::eval)

        override fun close() = oracle.close()
    }

    private fun verdict(case: FuzzCase, opa: (FuzzCase) -> Outcome): Verdict {
        if ("rego.metadata" in case.query) return Verdict.Skipped("the query has rego.metadata, which needs a rule")
        val modules = case.modules.withIndex().associate { (i, text) -> RegoFileName("m$i.rego") to RegoFile(text) }
        val input = case.input?.let(JsonReader::parse)
        val data = JsonReader.parse(case.data)
        val expected = values { REGO.compile(modules).query(case.query, input, data).map { it.getValue(OUTPUT) } }
        if (expected is Outcome.Failure) return Verdict.Skipped("the normal evaluation gives an error: ${expected.code}")
        val residual = try {
            val partial = REGO.compile(modules).partial(case.query, input, data, case.unknowns!!, case.options)
            residualText(json(partial.queriesJson()), json(partial.supportJson()), OUTPUT)
        } catch (e: RegoException) {
            return Verdict.Skipped("the partial evaluation gives an error: ${e.code}")
        }
        val all = modules + residual.withIndex().associate { (i, text) -> RegoFileName("residual$i.rego") to RegoFile(text) }
        val actual = values { (RESIDUAL_ENGINE.compile(all).eval("data.fuzz_residual.r", input, data) as? SetV)?.toList().orEmpty() }
        // For example, the name of a support rule can be a keyword, and a string can have bytes that are not UTF-8.
        if (actual is Outcome.Failure && actual.code == RegoException.PARSE || residual.any { '�' in it }) return Verdict.Skipped("Rego text cannot have the residual queries")
        val difference = differenceOf(actual, expected) ?: return Verdict.Holds
        val copied = differenceOf(outcome(REGO, case), opa(case)) == null
        return PolicyFault(
            difference.kind.name, difference.signature + if (copied) " | OPA gives the same residual queries" else " | OPA gives other residual queries", case,
            "a normal evaluation: $expected", "the residual queries give: $actual\n${residual.joinToString("\n")}",
        )
    }

    /** The set of the values, or the error. Two equal numbers are one number in a set, for example `0` and `-0`. */
    private fun values(evaluate: () -> List<Value>): Outcome = try {
        Outcome.Solutions(json(evaluate()).map { it.text(exactNumbers = false) }.distinct())
    } catch (e: RegoException) {
        Outcome.Failure(e.code, e.message)
    }

    private fun json(values: List<Value>) = values.map { Json.parse(JsonWriter.write(it).toString()) }

    private companion object {
        /** The var of a query with the values of all its vars. */
        const val OUTPUT = "fuzz_output"
    }
}
