package rego4k.testing.rules

import rego4k.ast.Expr
import rego4k.ast.Module
import rego4k.ast.Rule
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.ArrayTerm
import rego4k.ast.terms.Call
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Var
import rego4k.ast.terms.text
import rego4k.ast.traversals.collectVars
import rego4k.ast.traversals.exprs
import rego4k.testing.rules.TestRule.Companion.SKIPPED_TEST_PREFIX
import rego4k.testing.rules.TestRule.Companion.TEST_PREFIX
import rego4k.testing.rules.TestRule.Companion.isGround
import rego4k.testing.rules.TestRule.Companion.partName
import rego4k.values.Str

/**
 * The test rules of parsed modules, and the modules with the two rewrites of OPA's test runner. The compiler compiles
 * the rewritten [modules], and the runner evaluates the [tests].
 * 1. A second rule with the name of a test gets a new name (`rewriteDuplicateTestNames`): `test_allow#01`, then
 *    `test_allow#02`, and so on. Thus each rule of a test is a separate test.
 * 2. A test rule with a var in its ref head gets a call of `internal.test_case` (`injectTestCaseFunc`), after the first
 *    expression where each var of the head occurs. The call gives the path of the test case to the trace. Thus the
 *    runner knows each test case that the rule reached, also when the body fails after the call.
 *
 * ```rego
 * test_sums[tc.note] if {
 *     some tc in cases
 *     internal.test_case([tc.note])        # the rewrite adds this call
 *     tc.a + 1 == tc.sum
 * }
 * ```
 *
 * OPA's runner finds the modules in the order of a Go map, so the new names of rules in other modules can change from
 * run to run. rego4k gives the new names in the order of the [modules].
 */
class TestRules(parsed: List<Module>) {
    val modules: List<Module>
    val tests: List<TestRule>

    init {
        val counts = HashMap<String, Int>()
        val tests = ArrayList<TestRule>()
        modules = parsed.map { module ->
            module.copy(rules = module.rules.map { parsedRule ->
                val ref = testRef(parsedRule.head.ref) ?: return@map parsedRule
                val rule = if (partName(ref.path.lastOrNull() ?: ref.head).startsWith(TEST_PREFIX)) {
                    val key = TestRule(module, parsedRule, ref).document.text()
                    val count = counts[key] ?: 0
                    counts[key] = count + 1
                    withTestCases(if (count == 0) parsedRule else renamed(parsedRule, ref, count), ref)
                } else parsedRule
                tests += TestRule(module, rule, testRef(rule.head.ref)!!)
                rule
            })
        }
        this.tests = tests
    }

    companion object {
        /**
         * The ref of [head] to its first part with the prefix `test_` or `todo_test_`, in its ground parts. If it has no
         * such part, the rule is not a test, and the function gives null.
         */
        fun testRef(head: Ref): Ref? {
            val parts = listOf(head.head) + head.path.takeWhile { it.isGround }
            val index = parts.indexOfFirst { partName(it).let { name -> name.startsWith(TEST_PREFIX) || name.startsWith(SKIPPED_TEST_PREFIX) } }
            return if (index < 0) null else Ref(head.head, head.path.subList(0, index))
        }

        /** [rule] with the name `<name>#<count>` in place of the last part of [ref], with two digits at least. */
        private fun renamed(rule: Rule, ref: Ref, count: Int): Rule {
            val name = partName(ref.path.lastOrNull() ?: ref.head) + "#%02d".format(count)
            val head = rule.head.ref
            val ref = if (ref.path.isEmpty()) head.copy(head = Var(name))
            else head.copy(path = head.path.subList(0, ref.path.size - 1) + Scalar(Str(name)) + head.path.subList(ref.path.size, head.path.size))
            return when (rule) {
                is Rule.Default -> rule.copy(head = rule.head.copy(ref = ref))
                is Rule.Defined -> rule.copy(head = rule.head.copy(ref = ref))
            }
        }

        /**
         * [rule] with a call of `internal.test_case` with the parts of its head after [ref], if it has such parts and
         * does not call `internal.test_case` itself. The call comes after the first expression where each var of these
         * parts occurs, or first if they have no vars. A rule without a body (`test_x["a"] := 1`) gets no call: its
         * value has its test case, and the body of OPA's rule (`true`) cannot fail after the call.
         */
        private fun withTestCases(rule: Rule, ref: Ref): Rule {
            if (rule !is Rule.Defined || rule.body.isEmpty()) return rule
            val parts = rule.head.ref.path.drop(ref.path.size)
            if (parts.isEmpty() || rule.body.any { e -> e.exprs().any { it.call?.opName == TEST_CASE } }) return rule
            val vars = HashSet<String>().also { vars -> parts.forEach { collectVars(it, vars, includeClosures = true) } }
            val index = vars.maxOfOrNull { v -> rule.body.indexOfFirst { e -> v in exprVars(e) } } ?: -1
            val call = Expr(TermExpr(Call(Ref(Var("internal"), listOf(Scalar(Str("test_case")))), listOf(ArrayTerm(parts)))))
            return rule.copy(body = rule.body.subList(0, index + 1) + call + rule.body.subList(index + 1, rule.body.size))
        }

        private val Expr.call: Call? get() = (kind as? TermExpr)?.term as? Call

        private fun exprVars(e: Expr): Set<String> = LinkedHashSet<String>().also { collectVars(e, it, deep = true, declarations = true) }

        private const val TEST_CASE = "internal.test_case"
    }
}
