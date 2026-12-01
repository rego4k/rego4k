package rego4k.evaluator.rules.indexes.conditions

import rego4k.ast.terms.*

// The conditions of `a = b` (`updateEq` in OPA's `v1/ast/index.go`). The compiler of OPA makes `:=` and `==` into `=`
// (see `opaBody`).

/**
 * `ref = value` or `value = ref` (OPA's `updateEq`): the ref must match the value. The value can be a constant, a
 * flat array, or a var. A var with no constant value makes a condition "is defined", and then the var names the ref.
 */
internal fun RefIndices.updateEq(a: Term, b: Term, constants: MutableMap<String, Term>) {
    if (!eqOperandsToRefAndValue(a, b, constants)) eqOperandsToRefAndValue(b, a, constants)
}

/**
 * Reads `a = b` with [a] as the ref (OPA's `eqOperandsToRefAndValue`). Returns true if it adds a condition.
 * - If [a] is a var, it records what [b] tells about it: a constant value, or the constant value of another var. If
 *   [a] names a ref, the ref must match [b].
 * - If [a] is a ref that OPA indexes, it must match [b].
 */
private fun RefIndices.eqOperandsToRefAndValue(a: Term, b: Term, constants: MutableMap<String, Term>): Boolean {
    when (a) {
        is Var -> {
            if (isConstant(b)) constants[a.name] = b
            else if (b is Var) constants[b.name]?.let { constants[a.name] = it }
            val value = indexValue(b) ?: return false
            val ref = resolveVarToRef(a) ?: return false
            insert(RefIndex(table.intern(ref), value))
            return true
        }
        is Ref -> {
            val ref = resolveRefHead(a)?.let(::validRef) ?: return false
            val value = if (b is Var) constants[b.name] ?: b else indexValue(b) ?: return false
            insert(RefIndex(table.intern(ref), value))
            return true
        }
        else -> return false
    }
}

/** [b] if a level of the trie can hold it (OPA's `indexValue`): a scalar, a var, or an array of scalars and vars. */
private fun indexValue(b: Term): Term? = when (b) {
    is Var -> b
    is Scalar -> b.takeIf { scalarOf(it) != null }
    is ArrayTerm -> b.takeIf { it.items.all { item -> item is Var || scalarOf(item) != null } }
    else -> null
}

/** Returns true if [t] has no var, no ref, no call and no comprehension (OPA's `IsConstant`). */
private fun isConstant(t: Term): Boolean = when (t) {
    is Scalar -> true
    is ArrayTerm -> t.items.all(::isConstant)
    is SetTerm -> t.items.all(::isConstant)
    is ObjectTerm -> t.entries.all { (k, v) -> isConstant(k) && isConstant(v) }
    else -> false
}
