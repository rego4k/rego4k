package rego4k.partial.saves

import rego4k.ast.Body
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.values.Str

/**
 * A rule of a support module: the head and the [body]. [ref] is the ref of the head in its package, with a var as its
 * first term, for example `[dflt]` or `[p, x]`. [name] is OPA's `Head.Name`: the name of a rule whose ref has one term,
 * or null.
 */
class SupportRule(
    val name: String?,
    val ref: List<Term>,
    val args: List<Term>?,
    val key: Term?,
    val value: Term?,
    val body: Body,
    val isDefault: Boolean,
)

/** A support module: the ref of its package, from `data`, and its rules in the order of their inserts. */
class SupportModule @JvmOverloads constructor(val pkg: List<Term>, val rules: MutableList<SupportRule> = ArrayList())

/**
 * The support modules of a partial evaluation (OPA's `saveSupport`): the rules that the residual queries refer to. The
 * evaluator adds the rules while it runs, and the modules are complete when it ends.
 */
class Support {
    private val modules = LinkedHashMap<List<Term>, SupportModule>()

    val list: List<SupportModule> get() = modules.values.toList()

    /** True if a rule of the module of [path] has the ref of [path] in its package. */
    fun exists(path: List<Term>): Boolean {
        val (pkg, rule) = split(path)
        val module = modules[pkg] ?: return false
        if (rule.size == 1) return module.rules.any { it.name == (rule[0] as Var).name }
        return module.rules.any { r -> r.ref.size >= rule.size && rule.indices.all { r.ref[it] == rule[it] } }
    }

    /** Adds [rule] to the module of the package of [path] (see [split]). */
    fun insert(path: List<Term>, rule: SupportRule) = insertByPkg(split(path).first, rule)

    /** Adds [rule] to the module of the package [pkg]. */
    fun insertByPkg(pkg: List<Term>, rule: SupportRule) {
        modules.getOrPut(pkg) { SupportModule(pkg) }.rules += rule
    }

    companion object {
        /**
         * The package and the rule ref of [path], as OPA's `splitPackageAndRule`: the rule ref starts at the last string
         * of the leading strings that can be a var. Its first term becomes a var.
         */
        fun split(path: List<Term>): Pair<List<Term>, List<Term>> {
            val strings = path.drop(1).takeWhile { (it as? Scalar)?.value is Str }.size + 1
            var start = 2
            for (i in 2 until strings) {
                if (IDENTIFIER.matches(((path[i] as Scalar).value as Str).value)) start = i else break
            }
            val rule = path.drop(start)
            return path.take(start) to listOf<Term>(Var(((rule[0] as Scalar).value as Str).value)) + rule.drop(1)
        }

        private val IDENTIFIER = Regex("[a-zA-Z_][a-zA-Z0-9_]*")
    }
}
