package rego4k.testing.rules

import rego4k.ast.Module
import rego4k.ast.Rule
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.ast.terms.text
import rego4k.ast.traversals.collectVars
import rego4k.values.Str

/**
 * A test rule of a module (see [TestRules]). Its [ref] is the ref of its head to the part with the prefix `test_` or
 * `todo_test_`, as OPA's `ruleName` gives it.
 *
 * ```rego
 * package authz_test
 * test_allow if { ... }               # ref test_allow, name "test_allow", document data.authz_test.test_allow
 * users.test_admin if { ... }         # ref users.test_admin
 * test_sums[tc.note] if { ... }       # ref test_sums. It has test cases.
 * ```
 */
class TestRule(val module: Module, val rule: Rule, val ref: Ref) {
    /** The ref of the package, for example `data.authz_test`. */
    val pkg: Ref get() = Ref(Var("data"), listOf(Scalar(Str((module.pkg.head as Var).name))) + module.pkg.path)

    /** The name of the test, for example `test_allow`. */
    val name: String get() = ref.text()

    /** The ref of the document of the test. The query of the test is this ref, for example `data.authz_test.test_allow`. */
    val document: Ref get() = Ref(pkg.head, pkg.path + Scalar(Str((ref.head as Var).name)) + ref.path)

    /** True if the name of the test starts with `todo_test_`. Then the runner skips it. */
    val skipped: Boolean get() = !partName(ref.path.lastOrNull() ?: ref.head).startsWith(TEST_PREFIX)

    /**
     * True if the rule gives one key of an object, as OPA's `DocKind` is `PartialObjectDoc`. Then the value of the test
     * is an object, and its keys are test cases (see [rego4k.testing.TestCase]). The rule is not a function and not a
     * `contains` rule, and one of these is true:
     * - Its ref has a var: `test_sums[tc.note] if { ... }`.
     * - It has no `if`, a value, and a ref with two parts: `test_x["a"] := 1`. OPA's parser makes the second part the key
     *   of the rule, as for the `p[x] = y` of Rego v0.
     */
    val hasTestCases: Boolean get() {
        val head = rule.head
        if (head.args != null || head.key != null) return false
        val withoutIf = rule is Rule.Defined && rule.body.isEmpty()
        return head.ref.path.any { !it.isGround } || withoutIf && head.ref.path.size == 1 && head.value != null
    }

    companion object {
        const val TEST_PREFIX = "test_"
        const val SKIPPED_TEST_PREFIX = "todo_test_"

        /** The name of a part of a ref: the name of a var, or a string. Other terms have no name. */
        fun partName(t: Term): String = when {
            t is Var -> t.name
            t is Scalar && t.value is Str -> (t.value as Str).value
            else -> ""
        }

        /** True if the term has no vars, as OPA's `IsGround`. */
        val Term.isGround: Boolean get() = HashSet<String>().also { collectVars(this, it, includeClosures = true) }.isEmpty()
    }
}
