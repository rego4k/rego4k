package rego4k.ast.term

/** `head.path[0].path[1]...`. The head is a Var for plain refs, or any term (call, array, ...). */
data class Ref(val head: Term, val path: List<Term>) : Term {
    fun append(t: Term) = Ref(head, path + t)
    val headVar get() = head as? Var
}

fun refToName(ref: Ref): String = buildString {
    append((ref.head as Var).name)
    ref.path.forEach { append('.').append(((it as Scalar).value as rego4k.Str).value) }
}
