package rego4k.stdlib.graphql.validation.rules.overlaps

import rego4k.stdlib.graphql.ast.Argument
import rego4k.stdlib.graphql.ast.Field
import rego4k.stdlib.graphql.ast.FragmentSpread
import rego4k.stdlib.graphql.ast.Selection
import rego4k.stdlib.graphql.ast.Type
import rego4k.stdlib.graphql.ast.Value
import rego4k.stdlib.graphql.ast.ValueKind
import rego4k.stdlib.graphql.schema.Schema
import java.util.IdentityHashMap
import rego4k.optins.Rego4kVolatile

/**
 * gqlparser's `overlappingFieldsCanBeMergedManager` (the algorithm of graphql-js). The letters in the comments are the
 * steps of gqlparser. The memos make sure that a cycle of fragments ends, and that a pair is compared one time.
 */
@Rego4kVolatile class ConflictFinder(private val schema: Schema) {
    private val comparedFieldsAndFragmentPairs = ComparedPairs<CollectedFields, String>()
    private val comparedFragmentPairs = ComparedPairs<String, String>()
    private val collected = IdentityHashMap<List<Selection>, CollectedFields>()

    /** As in gqlparser, all empty selection sets share one collection. */
    private val emptyCollection = CollectedFields(emptyMap(), emptyList())

    private fun collect(selectionSet: List<Selection>): CollectedFields =
        if (selectionSet.isEmpty()) emptyCollection else collected.getOrPut(selectionSet) { CollectedFields.of(selectionSet) }

    fun findConflictsWithin(selectionSet: List<Selection>): List<Conflict> {
        if (selectionSet.isEmpty()) return emptyList()
        val conflicts = ArrayList<Conflict>()
        val fields = collect(selectionSet)
        // (A) The conflicts within the fields of this selection set.
        for (sameName in fields.fields.values) {
            for ((i, a) in sameName.withIndex()) for (b in sameName.drop(i + 1)) findConflict(false, a, b)?.let { conflicts += it }
        }
        for ((i, a) in fields.spreads.withIndex()) {
            // (B) The conflicts between the fields and each fragment.
            collectBetweenFieldsAndFragment(conflicts, false, fields, a)
            // (C) The conflicts between each pair of fragments.
            for (b in fields.spreads.drop(i + 1)) collectBetweenFragments(conflicts, false, a, b)
        }
        return conflicts
    }

    private fun collectBetweenFieldsAndFragment(conflicts: MutableList<Conflict>, areMutuallyExclusive: Boolean, fields: CollectedFields, spread: FragmentSpread) {
        if (comparedFieldsAndFragmentPairs.has(fields, spread.name, areMutuallyExclusive)) return
        comparedFieldsAndFragmentPairs.add(fields, spread.name, areMutuallyExclusive)
        val fragment = spread.definition ?: return
        val fragmentFields = collect(fragment.selectionSet)
        if (fields === fragmentFields) return
        // (D) The conflicts between the fields and the fields of the fragment.
        collectBetween(conflicts, areMutuallyExclusive, fields, fragmentFields)
        // (E) The conflicts between the fields and the fragments that the fragment spreads.
        for (s in fragmentFields.spreads) collectBetweenFieldsAndFragment(conflicts, areMutuallyExclusive, fields, s)
    }

    private fun collectBetweenFragments(conflicts: MutableList<Conflict>, areMutuallyExclusive: Boolean, spreadA: FragmentSpread, spreadB: FragmentSpread) {
        if (spreadA.name == spreadB.name) return
        if (comparedFragmentPairs.has(spreadA.name, spreadB.name, areMutuallyExclusive)) return
        comparedFragmentPairs.add(spreadA.name, spreadB.name, areMutuallyExclusive)
        comparedFragmentPairs.add(spreadB.name, spreadA.name, areMutuallyExclusive)
        val fragmentA = spreadA.definition ?: return
        val fragmentB = spreadB.definition ?: return
        val fieldsA = collect(fragmentA.selectionSet)
        val fieldsB = collect(fragmentB.selectionSet)
        // (F) The conflicts between the fields of the two fragments.
        collectBetween(conflicts, areMutuallyExclusive, fieldsA, fieldsB)
        // (G) The conflicts between each fragment and the fragments that the other fragment spreads.
        for (s in fieldsB.spreads) collectBetweenFragments(conflicts, areMutuallyExclusive, spreadA, s)
        for (s in fieldsA.spreads) collectBetweenFragments(conflicts, areMutuallyExclusive, s, spreadB)
    }

    private fun findConflictsBetweenSubSelectionSets(areMutuallyExclusive: Boolean, selectionSetA: List<Selection>, selectionSetB: List<Selection>): List<Conflict> {
        val conflicts = ArrayList<Conflict>()
        val fieldsA = collect(selectionSetA)
        val fieldsB = collect(selectionSetB)
        // (H) The conflicts between the two collections of fields.
        collectBetween(conflicts, areMutuallyExclusive, fieldsA, fieldsB)
        // (I) The conflicts between each collection of fields and the fragments of the other selection set.
        for (s in fieldsB.spreads) collectBetweenFieldsAndFragment(conflicts, areMutuallyExclusive, fieldsA, s)
        for (s in fieldsA.spreads) collectBetweenFieldsAndFragment(conflicts, areMutuallyExclusive, fieldsB, s)
        // (J) The conflicts between the fragments of the two selection sets.
        for (a in fieldsA.spreads) for (b in fieldsB.spreads) collectBetweenFragments(conflicts, areMutuallyExclusive, a, b)
        return conflicts
    }

    private fun collectBetween(conflicts: MutableList<Conflict>, parentFieldsAreMutuallyExclusive: Boolean, fieldsA: CollectedFields, fieldsB: CollectedFields) {
        for ((responseName, sameNameA) in fieldsA.fields) {
            val sameNameB = fieldsB.fields[responseName] ?: continue
            for (a in sameNameA) for (b in sameNameB) findConflict(parentFieldsAreMutuallyExclusive, a, b)?.let { conflicts += it }
        }
    }

    private fun findConflict(parentFieldsAreMutuallyExclusive: Boolean, a: Field, b: Field): Conflict? {
        val parentA = a.objectDefinition ?: return null
        val parentB = b.objectDefinition ?: return null
        val defA = a.definition
        val defB = b.definition
        // Two fields of different object types can never be in the same response.
        val areMutuallyExclusive = parentFieldsAreMutuallyExclusive ||
            parentA.name != parentB.name && parentA.kind == "OBJECT" && parentB.kind == "OBJECT" && defA != null && defB != null
        if (!areMutuallyExclusive) {
            if (a.name != b.name) return Conflict(a.responseName, "\"${a.name}\" and \"${b.name}\" are different fields", emptyList(), b.position)
            if (!sameArguments(a.arguments, b.arguments)) return Conflict(a.responseName, "they have differing arguments", emptyList(), b.position)
        }
        if (defA != null && defB != null && doTypesConflict(defA.type, defB.type)) {
            return Conflict(a.responseName, "they return conflicting types \"${defA.type}\" and \"${defB.type}\"", emptyList(), b.position)
        }
        val subConflicts = findConflictsBetweenSubSelectionSets(areMutuallyExclusive, a.selectionSet, b.selectionSet)
        return if (subConflicts.isEmpty()) null else Conflict(a.responseName, "", subConflicts, b.position)
    }

    /**
     * Tells if two types cannot apply to one value. The list and non-null wrappers must be the same. Two composite types
     * do not conflict here, because the subfields are compared later. A leaf type conflicts with each other type.
     */
    private fun doTypesConflict(type1: Type, type2: Type): Boolean {
        if (type1.nonNull != type2.nonNull || (type1.elem == null) != (type2.elem == null)) return true
        if (type1.elem != null && type2.elem != null) return doTypesConflict(type1.elem, type2.elem)
        val t1 = schema.types.getValue(type1.namedType)
        val t2 = schema.types.getValue(type2.namedType)
        return (t1.isLeafType || t2.isLeafType) && t1.name != t2.name
    }
}

/** Tells if two lists of arguments have the same names with the same values, in any order. */
private fun sameArguments(args1: List<Argument>, args2: List<Argument>): Boolean =
    args1.size == args2.size && args1.all { a1 -> args2.any { a2 -> a1.name == a2.name && sameValue(a1.value, a2.value) } }

/** Tells if two values are the same. The fields of an object can be in any order. The items of a list must be in the same order. */
private fun sameValue(value1: Value, value2: Value): Boolean {
    if (value1.kind != value2.kind || value1.raw != value2.raw || value1.children.size != value2.children.size) return false
    val children1 = if (value1.kind == ValueKind.ObjectValue) value1.children.sortedBy { it.name } else value1.children
    val children2 = if (value2.kind == ValueKind.ObjectValue) value2.children.sortedBy { it.name } else value2.children
    return children1.zip(children2).all { (c1, c2) -> c1.name == c2.name && sameValue(c1.value, c2.value) }
}
