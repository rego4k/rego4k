package rego4k.compiler.typecheck

import rego4k.ast.traversals.compareTerms
import rego4k.ast.terms.*
import rego4k.types.ArrayType
import rego4k.types.ObjectType
import rego4k.types.ScalarType
import rego4k.types.SetType
import rego4k.types.Type
import rego4k.types.or
import rego4k.types.select
import rego4k.types.values
import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value
import rego4k.trampolines.checkpoint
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

/**
 * The types of the vars and the refs in one body (`TypeEnv` in OPA). A body of a closure wraps the environment of the
 * body around it ([next]). [checker] examines the bodies of comprehensions to get their types.
 */
@Rego4kVolatile class TypeEnv(val next: TypeEnv?, val checker: BodyChecker) {
    var tree = TypeTree()

    /** The node that holds the types of the vars. A `with` modifier makes an environment that shares the vars of [next]. */
    var vars = tree

    fun wrap() = TypeEnv(this, checker)

    fun wrapWith() = TypeEnv(this, checker).also { it.vars = vars }

    /**
     * The number of changes to the types of this environment and of the environments around it. The number only grows.
     * Thus if it is the same, the environment has the same types.
     */
    fun version(): Long = generateSequence(this) { it.next }.sumOf { it.tree.changes + if (it.vars === it.tree) 0 else it.vars.changes }

    fun putVar(name: String, t: Type?) {
        vars.changes++
        vars.childOrNew(Str(name)).type = t
    }

    /**
     * The type of the term [t], or null if it is unknown. The function does a checkpoint of the trampoline, so a deep
     * term, for example 10000 nested comprehensions, does not overflow the stack.
     */
    suspend fun type(t: Term): Type? {
        checkpoint()
        return typeOf(t)
    }

    private suspend fun typeOf(t: Term): Type? = when (t) {
        is Scalar -> Type.of(t.value)
        is TemplateString -> ScalarType.STRING
        is ArrayTerm -> ArrayType(t.items.map { type(it) }, null)
        // As in OPA, the type of the last key that is not a constant, in OPA's order of terms, is the dynamic type of the object.
        is ObjectTerm -> {
            var dynamic: Pair<Type?, Type?>? = null
            val static = t.entries.sortedWith { a, b -> compareKeys(a.first, b.first) }.mapNotNull { (k, v) ->
                constantKey(k)?.let { it to type(v) } ?: run { dynamic = type(k) to type(v); null }
            }
            ObjectType(static, dynamic)
        }
        is SetTerm -> SetType(t.items.fold(null as Type?) { r, x -> or(r, type(x)) })
        is ArrayCompr -> checker.closure(this, t.body)?.let { ArrayType(emptyList(), it.type(t.head)) }
        is SetCompr -> checker.closure(this, t.body)?.let { SetType(it.type(t.head)) }
        is ObjectCompr -> checker.closure(this, t.body)?.let { ObjectType(emptyList(), it.type(t.key) to it.type(t.value)) }
        is Ref -> refType(t)
        // `input` and `data` are documents, not vars. Their types are the types of the refs `input` and `data`, as in OPA.
        is Var -> if (t.name in ROOTS) refType(Ref(t, emptyList())) else tree.children[Str(t.name)]?.type ?: next?.type(t)
        is Call -> null
    }

    /** The type of the value of [ref]. A ref into `data` or `input` that this environment does not know has any type. */
    suspend fun refType(ref: Ref): Type? {
        val head = ref.head as? Var ?: return selectRef(type(ref.head), ref.path)
        val node = tree.children[Str(head.name)] ?: return fallback(ref)
        return refType(node, ref, ref.path)
    }

    private suspend fun fallback(ref: Ref): Type? = next?.refType(ref) ?: if (ref.headVar?.name in ROOTS) Type.ANY else null

    private suspend fun refType(node: TypeTree, ref: Ref, tail: List<Term>): Type? {
        if (tail.isEmpty()) return extent(node)
        val key = (tail[0] as? Scalar)?.value
        if (node.isLeaf) {
            key?.let { node.children[it] }?.let { return refType(it, ref, tail.drop(1)) }
            return selectRef(node.type, tail)
        }
        if (key == null) return selectRef(extent(node), tail)
        val child = node.children[key] ?: return fallback(ref)
        return refType(child, ref, tail.drop(1))
    }

    /** The type of the whole document at [node]: its type if it is a leaf, or else an object of the types of its children. */
    fun extent(node: TypeTree): Type? {
        if (node.isLeaf) return node.type
        val static = node.children.filterKeys { it is Str || it is Num || it is Bool }.map { (k, c) -> k to extent(c) }
        return ObjectType(static, ScalarType.STRING to Type.ANY)
    }

    companion object {
        val ROOTS = setOf("data", "input")
    }
}

/** The type at the end of the ref path [path] in a value of type [t]. A var in the path selects any element. */
@Rego4kVolatile fun selectRef(t: Type?, path: List<Term>): Type? {
    if (t == null || path.isEmpty()) return t
    val head = path[0]
    return if (head is Scalar) selectRef(select(t, head.value), path.drop(1))
    else if (isEmptyCollection(t)) Type.ANY
    else selectRef(values(t), path.drop(1))
}

/** True if [t] is the type of a collection that can hold nothing: `{}`, `[]` or `set()`. */
@Rego4kVolatile fun isEmptyCollection(t: Type?): Boolean = when (t) {
    is ObjectType -> t.static.isEmpty() && t.dynamic == null
    is ArrayType -> t.static.isEmpty() && t.dynamic == null
    is SetType -> t.of == null
    else -> false
}

/**
 * The JSON value of the constant term [t] (`ast.JSON` in OPA), or null if [t] is not a constant. OPA uses this value as
 * a static key of the type of an object. A set is an array, and a key of an object that is not a string is its JSON text.
 */
@Rego4kVolatile fun constantKey(t: Term): Value? = constantKeys(t)

/** The function of [constantKey]. It is deep-recursive, so a deep term does not overflow the stack. */
private val constantKeys = DeepRecursiveFunction<Term, Value?> { t ->
    when (t) {
        is Scalar -> t.value
        is ArrayTerm -> Arr(t.items.map { callRecursive(it) ?: return@DeepRecursiveFunction null })
        is SetTerm -> Arr(t.items.sortedWith(::compareTerms).map { callRecursive(it) ?: return@DeepRecursiveFunction null })
        is ObjectTerm -> Obj(t.entries.map { (k, v) ->
            (callRecursive(k)?.let { if (it is Str) it else Str(jsonText(it)) } ?: return@DeepRecursiveFunction null) to
                (callRecursive(v) ?: return@DeepRecursiveFunction null)
        })
        else -> null
    }
}

/**
 * OPA's order of two keys of an object term in the type checker. OPA gives each var that its compiler makes or declares
 * the name `__localN__`, with N in the order of the rewrites. `Expansion` and `DynamicTerms` give such a var a name that
 * ends with `$eN` or `$dN`, with N in the same order. Thus two such vars come in the order of N. Such a var comes
 * before a var of the source whose name comes after `__local` in the order of text.
 * Limit: OPA compares the names as text, so `__local10__` comes before `__local9__`. rego4k compares the numbers.
 */
private fun compareKeys(a: Term, b: Term): Int {
    if (a !is Var || b !is Var) return compareTerms(a, b)
    val na = localNumber(a)
    val nb = localNumber(b)
    if (na != null && nb != null) return na.compareTo(nb)
    return (if (na != null) "__local" else a.name).compareTo(if (nb != null) "__local" else b.name)
}

/** The number N of a var whose name ends with `$eN` or `$dN`, or null for another var. */
private fun localNumber(v: Var): Int? = LOCAL_NAME.find(v.name)?.groupValues?.get(1)?.toInt()

private val LOCAL_NAME = Regex("""\$[ed](\d+)$""")

/** [v] as Go's `encoding/json` writes it:without spaces, with sorted keys, and with `<`, `>` and `&` escaped. */
private fun jsonText(v: Value): String = jsonTexts(v)

/** The function of [jsonText]. It is deep-recursive, so a deep value does not overflow the stack. */
private val jsonTexts = DeepRecursiveFunction<Value, String> { v ->
    when (v) {
        is Str -> buildString {
            append('"')
            for (c in v.value) when {
                c == '"' -> append("\\\"")
                c == '\\' -> append("\\\\")
                c == '\n' -> append("\\n")
                c == '\r' -> append("\\r")
                c == '\t' -> append("\\t")
                c == '\b' -> append("\\b")
                c == '\u000c' -> append("\\f")
                c < ' ' || c in "<>&\u2028\u2029" -> append("\\u%04x".format(c.code))
                else -> append(c)
            }
            append('"')
        }
        is Arr -> v.items.map { callRecursive(it) }.joinToString(",", "[", "]")
        is Obj -> v.entries.map { (k, x) -> callRecursive(k) + ":" + callRecursive(x) }.joinToString(",", "{", "}")
        is Num -> v.text
        // `null` and the booleans. The constant key has no sets.
        else -> v.toString()
    }
}
