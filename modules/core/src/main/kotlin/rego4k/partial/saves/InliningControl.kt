package rego4k.partial.saves

import rego4k.ast.terms.Term

/**
 * The refs that the partial evaluator must not inline (OPA's `inliningControl`). Each frame of the stack has refs. An
 * internal frame comes from a `with` modifier: OPA's rule index ignores it. The first frame holds the refs of the option
 * `--disable-inlining`. [shallow] is the option `--shallow-inlining`: the evaluator inlines no rule that depends on an
 * unknown. [nondeterministicBuiltins] is the option `--nondeterminstic-builtins`: the evaluator calls a
 * nondeterministic builtin if its operands are known, and does not save the call.
 */
class InliningControl(val shallow: Boolean, val nondeterministicBuiltins: Boolean) {
    private class Frame(val internal: Boolean, val refs: List<List<Term>>)

    private val frames = ArrayList<Frame>()

    fun push(refs: List<List<Term>>, internal: Boolean) {
        frames += Frame(internal, refs)
    }

    fun pop() {
        frames.removeAt(frames.lastIndex)
    }

    /** True if a frame has a ref that is a prefix of [ref], or that [ref] is a prefix of. With [ignoreInternal], the internal frames do not count. */
    fun disabled(ref: List<Term>, ignoreInternal: Boolean): Boolean = frames.any { frame ->
        (!frame.internal || !ignoreInternal) && frame.refs.any { other -> prefix(other, ref) || prefix(ref, other) }
    }

    private fun prefix(prefix: List<Term>, ref: List<Term>) = prefix.size <= ref.size && prefix.indices.all { prefix[it] == ref[it] }
}
