package rego4k.evaluator.rules.indexes.conditions

import rego4k.ast.terms.*
import rego4k.ast.traversals.compareTerms
import rego4k.optins.Rego4kVolatile

// The conditions of membership: `x in xs` (`updateMember` in OPA's `v1/ast/index.go`), a key of a collection of the
// base data (`updateCollectionKey`), and the locals that are elements of a collection (`recordElement`).

/** `lhs in rhs` (OPA's `updateMember`): see [updateMemberRefInValue] and [updateMemberValueInRef]. */
@Rego4kVolatile fun RefIndices.updateMember(lhs: Term, rhs: Term, constants: Map<String, Term>) {
    if (lhs is Var) resolveVarToRef(lhs)?.let { return updateMemberRefInValue(it, rhs, constants) }
    updateMemberValueInRef(lhs, rhs, constants)
}

/**
 * `value in ref` (OPA's `updateMemberValueInRef`): the collection at the ref must hold the scalar value. If the value
 * is a var, the ref must only be defined, and the var names the ref.
 */
private fun RefIndices.updateMemberValueInRef(lhs: Term, rhs: Term, constants: Map<String, Term>) {
    val value = (lhs as? Var)?.let { constants[it.name] } ?: lhs
    if (value !is Var && scalarOf(value) == null) return
    val ref = resolveAndValidateRef(rhs) ?: return
    insert(RefIndex(table.intern(ref), value, member = value !is Var))
}

/**
 * `ref in collection` (OPA's `updateMemberRefInValue`): the ref must have one of the members of the collection. OPA
 * indexes only a collection that is constant at its top level. A member that is a var stops the index. The members of
 * an object are its values, in the order of the keys.
 */
private fun RefIndices.updateMemberRefInValue(ref: IndexRef, rhs: Term, constants: Map<String, Term>) {
    val collection = if (rhs is Var) {
        constants[rhs.name] ?: if (resolveVarToRef(rhs) != null) return else rhs
    } else {
        rhs
    }
    val members = when (collection) {
        is ArrayTerm -> collection.items
        is SetTerm -> collection.items.sortedWith(::compareTerms).distinct()
        is ObjectTerm -> collection.entries.sortedWith { a, b -> compareTerms(a.first, b.first) }.map { it.second }
        else -> return
    }
    if (members.any { it is Var }) return
    insertMembers(ref, members)
}

/**
 * Adds a condition for each of the [members] of a collection: the value at [ref] can be each of them (OPA's
 * `insertMembers`). The first member goes through [RefIndices.insert]. The others are added once each.
 */
private fun RefIndices.insertMembers(ref: IndexRef, members: List<Term>) {
    val interned = table.intern(ref)
    if (members.size < 2) return members.forEach { insert(RefIndex(interned, it)) }
    insert(RefIndex(interned, members[0]))
    val ofRef = entries.filter { it.ref == interned }
    var concrete = ofRef.count { !it.isVar }
    val seen = ofRef.filter { !it.isAffix && !it.member }.mapTo(HashSet()) { it.value }
    for (m in members.drop(1)) {
        if (!seen.add(m)) continue
        concrete++
        entries += RefIndex(interned, m)
    }
    count(interned, members.size - 1)
    if (concrete > 1) alternate(interned, Alternation.CONVERGING)
}

/**
 * A ref alone, `data.groups.admins[k]` (OPA's `updateCollectionKey`): the value that the key k names must be a key of
 * the collection at the ground prefix, in the base data. Returns false if [ref] does not have this form.
 */
@Rego4kVolatile fun RefIndices.updateCollectionKey(ref: Ref): Boolean {
    if (ref.path.isEmpty() || (ref.head as? Var)?.name != "data") return false
    val collection = groundRef(ref.copy(path = ref.path.dropLast(1)))?.takeIf { !isVirtual(it) } ?: return false
    val key = ref.path.last() as? Var ?: return false
    val (keyRef, each) = elements[key.name]?.let { it to true } ?: (resolveVarToRef(key) to false)
    if (keyRef == null || isVirtual(keyRef)) return false
    recordMembership(Membership(keyRef, listOf(collection), each))
    return true
}

/**
 * Records that the local [v] is an element of the collection at a ref, if [src] iterates it (OPA's `recordElement`):
 * `v = input.users[_]`.
 */
@Rego4kVolatile fun RefIndices.recordElement(v: Var, src: Term) {
    if (src !is Ref || src.path.lastOrNull() !is Var) return
    val collection = resolveRefHead(src.copy(path = src.path.dropLast(1)))?.let(::validRef) ?: return
    elements[v.name] = collection
}
