package rego4k.ast.terms

import rego4k.ast.sources.Location
import rego4k.ast.traversals.equalNodes
import java.util.Objects

/**
 * A reference. It is a [head] followed by a [path] of keys. Each key uses a dot or brackets.
 *
 * ```rego
 * input.user                  # Ref(Var("input"), [Scalar("user")])
 * data.users[i].name          # Ref(Var("data"), [Scalar("users"), Var("i"), Scalar("name")])
 * input.roles[0]              # Ref(Var("input"), [Scalar("roles"), Scalar(0)]): number keys are Scalars too
 * f(x).name                   # Ref(Call(Ref(f), [x]), [Scalar("name")]): the head can be any term, here a Call
 * [1, 2, 3][i]                # Ref(ArrayTerm([1, 2, 3]), [Var("i")]): ... or an array
 * ```
 * Call operators are also refs, for example `count` and `data.lib.check`.
 */
data class Ref @JvmOverloads constructor(val head: Term, val path: List<Term>, override val location: Location? = null) : Term {
    private val hash = Objects.hash(head, path) // The parts computed their hashes when they were made, so this needs no recursion.

    override fun equals(other: Any?) = other is Ref && equalNodes(this, other)
    override fun hashCode() = hash

    /** Returns this ref with one more key. For example, `input.user` + `"name"` gives `input.user.name`. */
    fun append(t: Term) = copy(path = path + t)
    /**
     * If the head is a plain variable (`input`, `data`, a local variable or a rule name), this is the head.
     * Otherwise, it is null.
     */
    val headVar get() = head as? Var
}

/**
 * Returns the dotted name of a ref that has only a variable and string keys, for example a call operator.
 * Thus `data.lib.check` becomes `"data.lib.check"`, and `count` becomes `"count"`.
 * Another ref has its [text], as OPA names it: the call `input[0](1)` has the operator `input[0]`. No function has such a name.
 */
fun refToName(ref: Ref): String {
    val head = ref.head as? Var ?: return ref.text()
    val keys = ref.path.map { ((it as? Scalar)?.value as? rego4k.values.Str)?.value ?: return ref.text() }
    return (listOf(head.name) + keys).joinToString(".")
}
