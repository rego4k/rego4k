package rego4k.fuzz.generation.indexes

import rego4k.fuzz.generation.Else
import rego4k.fuzz.generation.Expr
import rego4k.fuzz.generation.Module
import rego4k.fuzz.generation.Program
import rego4k.fuzz.generation.Rule
import kotlin.random.Random

/**
 * Generates a random [Program] for the rule index. The same [random] state gives the same program.
 *
 * OPA's rule index decides which rules OPA evaluates. Each rule of a program starts with `to_number("<id>")`, a builtin
 * error with the id of the rule in its message. The program is strict, so the first rule that an engine evaluates
 * stops the query with its error. Thus the outcome tells which rule the index of each engine keeps first.
 *
 * The program has one to four definitions of one rule: a complete rule (with values that are the same or not, and
 * sometimes an `else` branch), a partial set, or a function. Each body has one to three conditions of the forms that
 * OPA's index reads (see [condition]) on refs to the input, the base data and the args of the function. The values of
 * the input and of the base data come from a small pool, so that the conditions often hold.
 */
class IndexGenerator(private val random: Random) {
    private var locals = 0

    fun program(): Program {
        val kind = Kind.entries.random(random)
        val rules = (0 until random.nextInt(1, 5)).map { rule(kind, it) }
        val module = Module(Program.PACKAGE, listOf("future.keywords.and", "future.keywords.or"), rules)
        val query = when (kind) {
            Kind.FUNCTION -> "x := data.p.f(${INPUT_REFS.random(random)}, ${INPUT_REFS.random(random)})"
            Kind.SET -> "x := data.p.s"
            else -> "x := data.p.r"
        }
        val input = if (random.nextInt(10) == 0) null else "{" + INPUT_KEYS.filter { chance() }.joinToString(", ") { "\"$it\": ${VALUES.random(random)}" } + "}"
        val data = "{\"d\": {\"v\": ${VALUES.random(random)}, \"g\": ${COLLECTIONS.random(random)}, \"h\": {\"a\": ${VALUES.random(random)}}}}"
        return Program(listOf(module), listOf(Expr.Text(query)), listOf("x"), input, data, strict = true)
    }

    private enum class Kind { COMPLETE, BOOLEAN, SET, FUNCTION }

    /** The definition [n] of the rule of [kind]. */
    private fun rule(kind: Kind, n: Int): Rule {
        val value = listOf("1", "1", "2").random(random)
        val head = when (kind) {
            Kind.COMPLETE -> "r := $value"
            Kind.BOOLEAN -> "r"
            Kind.SET -> "s contains $n"
            Kind.FUNCTION -> "f(x, y) := $value"
        }
        val elses = if (kind != Kind.SET && random.nextInt(4) == 0) listOf(Else(if (kind == Kind.BOOLEAN) null else value, body(kind, "r${n}e"))) else emptyList()
        return Rule(head, body(kind, "r$n"), elses)
    }

    /** A body with the error of [id] first, then one to three conditions. */
    private fun body(kind: Kind, id: String): List<Expr> {
        val refs = if (kind == Kind.FUNCTION) RULE_REFS + listOf("x", "y") else RULE_REFS
        return listOf(Expr.Text("to_number(\"$id\")")) + (0 until random.nextInt(1, 4)).flatMap { condition(refs.random(random)) }.map { Expr.Text(it) }
    }

    /**
     * The expressions of one condition on the ref [r], in one of the forms that OPA's index reads. The operands of `or`
     * and `and` read only the input and the base data: the type checker of rego4k does not agree with OPA's on an arg
     * of a function that an operand compares with a constant.
     */
    private fun condition(r: String): List<String> = when (random.nextInt(24)) {
        0 -> listOf("$r == ${constant()}")
        1 -> listOf("${constant()} == $r")
        2 -> listOf("$r = ${constant()}")
        3 -> local().let { l -> listOf("$l := $r", "$l == ${constant()}") }
        4 -> listOf("$r in [${constant()}, ${constant()}]")
        5 -> listOf("$r in [[${constant()}], ${constant()}]")
        6 -> listOf("$r in {\"k\": ${constant()}}")
        7 -> listOf("${constant()} in $r")
        8 -> listOf("$r[_] == ${constant()}")
        9 -> local().let { l -> listOf("$l := $r[_]", "$l == ${constant()}") }
        10 -> local().let { l -> listOf("some $l in [${constant()}, ${constant()}]", "$r == $l") }
        11 -> local().let { l -> local().let { k -> listOf("some $k, $l in {\"a\": ${constant()}, \"b\": ${constant()}}", "$r == $k") } }
        12 -> listOf("data.d.g[$r]")
        13 -> local().let { l -> listOf("$l := $r[_]", "data.d.g[$l]") }
        14 -> listOf("startswith($r, ${BASES.random(random)})")
        15 -> listOf("endswith($r, ${BASES.random(random)})")
        16 -> listOf("strings.any_prefix_match($r, [${BASES.random(random)}, ${BASES.random(random)}])")
        17 -> listOf("strings.any_suffix_match($r, ${BASES.random(random)})")
        18 -> listOf(GLOBS.random(random).replace("R", r))
        19 -> listOf(r)
        20 -> listOf("${RULE_REFS.random(random)} == ${constant()} or ${RULE_REFS.random(random)} == ${constant()}")
        21 -> listOf("{ ${condition(RULE_REFS.random(random)).joinToString("; ")} } or { ${condition(RULE_REFS.random(random)).joinToString("; ")} }")
        22 -> listOf("${RULE_REFS.random(random)} == ${constant()} and ${RULE_REFS.random(random)} == ${constant()}")
        else -> local().let { l -> listOf("$l := \"a\"", "data.d.h[$l] == ${constant()}") }
    }

    private fun constant() = CONSTANTS.random(random)

    private fun local() = "l${locals++}"

    private fun chance() = random.nextBoolean()

    private companion object {
        val INPUT_KEYS = listOf("a", "b", "c")
        val INPUT_REFS = listOf("input.a", "input.b", "input.c")
        val RULE_REFS = INPUT_REFS + listOf("input.c.k", "data.d.v")
        val CONSTANTS = listOf("\"a\"", "\"b\"", "\"/a/b\"", "\"a.b\"", "\"x.go\"", "1", "2", "true", "null")
        val BASES = listOf("\"/a\"", "\"/b\"", "\".go\"", "\"a\"", "\"\"")
        val GLOBS = listOf("glob.match(\"a.*\", [], R)", "glob.match(\"*.b\", [\".\"], R)", "glob.match(\"a:*\", [\":\"], R)", "glob.match(\"a.b\", [], R)")

        /** The values of the input and of the base data, as JSON. */
        val VALUES = CONSTANTS + listOf("\"/b\"", "\"b.c\"", "\"y.rego\"", "[\"a\", \"b\"]", "[\"a\"]", "[1]", "{\"k\": \"a\"}", "{\"k\": \"b\"}", "[\"/a/x\", \"y.go\"]")

        /** The values of `data.d.g`, the collection of the key conditions, as JSON. */
        val COLLECTIONS = listOf("{\"a\": true}", "{\"b\": 1, \"/a/b\": 2}", "[\"a\"]", "\"a\"", "{}")
    }
}
