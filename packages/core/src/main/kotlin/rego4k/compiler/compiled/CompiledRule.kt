package rego4k.compiler.compiled

import rego4k.ast.Rule
import rego4k.ast.terms.Term

/** A rule after compilation. The compiler resolves its names, renames its locals and reorders its bodies for safety. */
class CompiledRule(
    /** The head-ref terms that follow the ground prefix, for example `[x]` for `p[x] := ...`. These terms can contain vars. */
    val suffix: List<Term>,
    val rule: Rule,
    /** For a [Rule.Defined], the rule and its `else` branches, in order. Each one is resolved separately. For a [Rule.Default], this list is empty. */
    val elseChain: List<Rule.Defined>,
    /**
     * True for a rule `p.q := v` or `p["q"] := v` without a body. OPA's parser makes such a rule a partial object rule
     * with the key `q` (`Head.Key`). Thus OPA never stops at the first value of the rules of its path (early exit).
     */
    val isPartialObject: Boolean,
) {
    val kind get() = rule.kind
    val isDefault get() = rule is Rule.Default
    val arity get() = rule.head.args?.size ?: 0
}
