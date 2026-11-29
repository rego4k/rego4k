package rego4k.ast.term

/**
 * A reference: a [head] followed by a [path] of keys, written with dots or brackets.
 *
 * ```rego
 * input.user                  # Ref(Var("input"), [Scalar("user")])
 * data.users[i].name          # Ref(Var("data"), [Scalar("users"), Var("i"), Scalar("name")])
 * input.roles[0]              # Ref(Var("input"), [Scalar("roles"), Scalar(0)]): number keys are Scalars too
 * f(x).name                   # Ref(Call(Ref(f), [x]), [Scalar("name")]): the head can be any term, here a Call
 * [1, 2, 3][i]                # Ref(ArrayTerm([1, 2, 3]), [Var("i")]): ... or an array
 * ```
 * Call operators are refs as well: `count`, `data.lib.check`.
 */
data class Ref(val head: Term, val path: List<Term>) : Term {
    /** This ref with one more key: `input.user` + `"name"` is `input.user.name`. */
    fun append(t: Term) = Ref(head, path + t)
    /** The head, if it is a plain variable (`input`, `data`, a local, a rule name), else null. */
    val headVar get() = head as? Var
}

/**
 * The dotted name of a ref made only of a variable and string keys, such as a call operator:
 * `data.lib.check` becomes `"data.lib.check"`, `count` becomes `"count"`.
 */
fun refToName(ref: Ref): String = buildString {
    append((ref.head as Var).name)
    ref.path.forEach { append('.').append(((it as Scalar).value as rego4k.Str).value) }
}
