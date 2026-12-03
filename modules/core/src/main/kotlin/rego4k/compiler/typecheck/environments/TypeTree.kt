package rego4k.compiler.typecheck.environments

import rego4k.ast.terms.*
import rego4k.types.ObjectType
import rego4k.types.SetType
import rego4k.types.Type
import rego4k.types.or
import rego4k.values.Value
import rego4k.optins.Rego4kVolatile

/**
 * A tree of types, by the path of a ref (`TypeTree` in OPA). The children of the root have the names of the root vars:
 * `data`, `input`, the first part of the name of each builtin, and the local vars. A node with a type is a leaf.
 */
@Rego4kVolatile class TypeTree {
    var type: Type? = null
    val children = LinkedHashMap<Value, TypeTree>()

    /** The number of changes below this node with [put], [insert] and [TypeEnv.putVar]. See [TypeEnv.version]. */
    var changes = 0L

    val isLeaf get() = type != null

    fun childOrNew(key: Value): TypeTree = children.getOrPut(key) { TypeTree() }

    fun put(path: List<Value>, t: Type?) {
        changes++
        path.fold(this) { node, key -> node.childOrNew(key) }.type = t
    }

    /**
     * Puts [t] at [path], and merges it with the types that are there. If a node on the path is an object type,
     * [t] goes into the dynamic part of that object type (OPA's `Insert`).
     */
    suspend fun insert(path: List<Term>, t: Type, env: TypeEnv) {
        changes++
        var node = this
        path.forEachIndexed { i, term ->
            val key = (term as Scalar).value
            val child = node.children[key]
            if (child == null) node = node.childOrNew(key) else {
                val cv = child.type
                if (cv is ObjectType && i + 1 < path.size) child.type = insertIntoObject(cv, path.drop(i + 1), t, env)
                node = child
            }
        }
        node.type = mergeTypes(node.type, t)
        val merged = node.type
        if (t is ObjectType && node.children.isNotEmpty() && merged is ObjectType) {
            node.type = node.leaves().fold(merged) { o, (p, lt) -> insertIntoObject(o, p, lt, env) }
        }
    }

    /** The paths below this node to the leaves, with their types. */
    private fun leaves(): List<Pair<List<Term>, Type>> = children.flatMap { (k, c) ->
        if (c.isLeaf) listOf(listOf<Term>(Scalar(k)) to c.type!!) else c.leaves().map { (p, t) -> (listOf<Term>(Scalar(k)) + p) to t }
    }
}

private suspend fun insertIntoObject(o: ObjectType, path: List<Term>, t: Type, env: TypeEnv): ObjectType {
    if (path.isEmpty()) return o
    val key = env.type(path[0])
    val value: Type = if (path.size == 1) t else insertIntoObject(ObjectType(emptyList(), null), path.drop(1), t, env)
    val dynamic = o.dynamic?.let { (k, v) -> or(k, key) to or(v, value) } ?: (key to value)
    return ObjectType(o.static, dynamic)
}

/** The union of the types of two rules at one path (`mergeTypes` in OPA). */
@Rego4kVolatile fun mergeTypes(a: Type?, b: Type?): Type? {
    if (a == null) return b
    if (b == null) return a
    if (a is ObjectType && b is ObjectType && a.static.isEmpty() && b.static.isEmpty()) {
        val ad = a.dynamic ?: return b
        val bd = b.dynamic ?: return a
        return ObjectType(emptyList(), or(ad.first, bd.first) to mergeTypes(ad.second, bd.second))
    }
    if (a is SetType && b is SetType) return SetType(or(a.of, b.of))
    if (a is rego4k.types.AnyType && b !is rego4k.types.AnyType) return mergeTypes(b, a)
    return or(a, b)
}
