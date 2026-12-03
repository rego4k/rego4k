package rego4k.evaluator.rules.indexes.conditions

import rego4k.ast.terms.*
import rego4k.evaluator.constantValue
import rego4k.evaluator.contexts.Env
import rego4k.optins.Rego4kVolatile

// The conditions of `a = b` (`updateEq` and `updateEqWildcardRef` in OPA's `v1/ast/index.go`). The compiler of OPA
// makes `:=` and `==` into `=` (see `opaBody`).

/**
 * `ref = value` or `value = ref` (OPA's `updateEq`): the ref must match the value. The value can be a constant, a
 * flat array, or a var. A var with no constant value makes a condition "is defined", and then the var names the ref.
 */
@Rego4kVolatile fun RefIndices.updateEq(a: Term, b: Term, constants: MutableMap<String, Term>) {
    if (!eqOperandsToRefAndValue(a, b, constants)) eqOperandsToRefAndValue(b, a, constants)
}

/**
 * `ref[_] = value` or `value = ref[_]`, with a scalar value (OPA's `updateEqWildcardRef`): the collection at the ref
 * must hold the value. Returns false if [a] and [b] do not have this form.
 */
@Rego4kVolatile fun RefIndices.updateEqWildcardRef(a: Term, b: Term, constants: Map<String, Term>): Boolean =
    tryIndexWildcardRef(a, b, constants) || tryIndexWildcardRef(b, a, constants)

private fun RefIndices.tryIndexWildcardRef(a: Term, b: Term, constants: Map<String, Term>): Boolean {
    val ref = resolveRefHead(a as? Ref ?: return false) ?: return false
    if (ref.path.isEmpty() || ref.path.indexOfFirst { constantValue(it, Env()) == null } != ref.path.size - 1) return false
    val collection = validRef(ref.copy(path = ref.path.dropLast(1))) ?: return false
    val value = if (b is Var) constants[b.name] ?: b else indexValue(b) ?: return false
    if (scalarOf(value) == null) return false
    insert(RefIndex(table.intern(collection), value, member = true))
    return true
}

/**
 * Reads `a = b` with [a] as the ref (OPA's `eqOperandsToRefAndValue`). Returns true if it adds a condition.
 * - If [a] is a var, it records what [b] tells about it: a constant value, the binding of another var, or an iteration
 *   over a collection (see [recordIteration] and [recordElement]). If [a] names a ref, the ref must match [b]. If [a]
 *   is an element of a collection at a ref, the collection must hold the scalar [b].
 * - If [a] is a ref that OPA indexes, it must match [b].
 */
private fun RefIndices.eqOperandsToRefAndValue(a: Term, b: Term, constants: MutableMap<String, Term>): Boolean {
    when (a) {
        is Var -> {
            if (isConstant(b)) {
                constants[a.name] = b
            } else {
                if (b is Var) {
                    constants[b.name]?.let { constants[a.name] = it }
                    domains[b.name]?.let { domains[a.name] = it }
                    elements[b.name]?.let { elements[a.name] = it }
                }
                recordIteration(a, b, constants)
                recordElement(a, b)
            }
            val value = indexValue(b) ?: return false
            resolveVarToRef(a)?.let {
                insert(RefIndex(table.intern(it), value))
                return true
            }
            val collection = elements[a.name]
            if (collection != null && scalarOf(value) != null) {
                insert(RefIndex(table.intern(collection), value, member = true))
                return true
            }
            return false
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
private fun isConstant(t: Term): Boolean = constant(t)

/** The function of [isConstant]. It is deep-recursive, so a deep term does not overflow the stack. */
private val constant = DeepRecursiveFunction<Term, Boolean> { t ->
    when (t) {
        is Scalar -> true
        is ArrayTerm -> t.items.all { callRecursive(it) }
        is SetTerm -> t.items.all { callRecursive(it) }
        is ObjectTerm -> t.entries.all { (k, v) -> callRecursive(k) && callRecursive(v) }
        else -> false
    }
}
