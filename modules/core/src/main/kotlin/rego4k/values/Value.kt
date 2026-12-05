package rego4k.values

import rego4k.optins.Rego4kVolatile
import java.math.BigDecimal
import java.math.BigInteger

/**
 * A Rego value. Values are immutable. They have a total order, which is the same as the OPA order:
 * null < boolean < number < string < array < object < set.
 */
sealed class Value(
    /**
     * True for a lazy value, and for a collection that holds one. A lazy value gets its content only when a caller reads
     * it, and its hash reads all its content. Thus a deferred collection computes its hash only when a caller asks for it.
     */
    @property:Rego4kVolatile val deferred: Boolean,
) : Comparable<Value> {
    constructor() : this(deferred = false)

    @Rego4kVolatile abstract val sortOrder: Int

    /**
     * Compares two values of the same type by their content, and two collections element by element (see [elements]).
     * If the elements of one collection are a prefix of the elements of the other, the shorter collection comes first.
     * The function uses a loop and a stack, not recursion, so a value can have any depth of nesting.
     */
    override fun compareTo(other: Value): Int {
        val open = ArrayList<Pair<Iterator<Value>, Iterator<Value>>>() // the elements of the collections that the loop compares
        var a = this
        var b = other
        while (true) {
            if (a !== b) {
                val c = a.sortOrder.compareTo(b.sortOrder)
                if (c != 0) return c
                when (a) {
                    is Null -> {}
                    is Bool -> a.value.compareTo((b as Bool).value).let { if (it != 0) return it }
                    is Num -> a.value.compareTo((b as Num).value).let { if (it != 0) return it }
                    is Str -> a.compareBytes(b as Str).let { if (it != 0) return it }
                    is Arr, is Obj, is SetV -> open += a.elements() to b.elements()
                }
            }
            while (true) {
                val (x, y) = open.lastOrNull() ?: return 0
                if (x.hasNext() && y.hasNext()) {
                    a = x.next()
                    b = y.next()
                    break
                }
                if (x.hasNext()) return 1
                if (y.hasNext()) return -1
                open.removeLast()
            }
        }
    }

    /** The elements of a collection, in the order that [compareTo] compares them. An object gives a key, its value, the next key, ... */
    private fun elements(): Iterator<Value> = when (this) {
        is Arr -> items.iterator()
        is SetV -> iterator()
        is Obj -> entries.asSequence().flatMap { sequenceOf(it.key, it.value) }.iterator()
        else -> emptyList<Value>().iterator()
    }

    /** The Rego type name, as `type_name` returns it. */
    abstract val typeName: String

    override fun toString(): String = RegoText.format(this)

    /**
     * The Kotlin data of this value: `null`, a `Boolean`, a `BigDecimal`, a `String`, a `List`, a `Map` or a `Set`. The
     * items, the keys and the values of a collection are Kotlin data too. A map keeps the order of the keys of the object.
     * A number is an exact `BigDecimal`, so compare it with `compareTo`, not with an `Int`.
     */
    fun toKotlin(): Any? = when (this) {
        is Null -> null
        is Bool -> value
        is Num -> value
        is Str -> value
        is Arr -> items.map { it.toKotlin() }
        is Obj -> entries.associate { (key, value) -> key.toKotlin() to value.toKotlin() }
        is SetV -> mapTo(LinkedHashSet()) { it.toKotlin() }
    }

    /** The Java data of this value: the same `null`, `Boolean`, `BigDecimal`, `String`, `List`, `Map` or `Set` as [toKotlin]. */
    fun toJava(): Any? = toKotlin()

    companion object {
        /**
         * The value of the Kotlin data [kotlin]. A [Value] stays the same. `null` is [Null], a `Boolean` is a [Bool], a
         * number is a [Num], a `String` is a [Str], a `Map` is an [Obj], a `Set` is a [SetV], and another `Iterable`, for
         * example a `List`, is an [Arr]. The items, the keys and the values of a collection can be any of these. Other
         * data gives an [IllegalArgumentException].
         *
         * ```
         * val input = Value.of(listOf("reports", 7))
         * ```
         */
        @JvmStatic
        fun of(kotlin: Any?): Value = when (kotlin) {
            null -> Null
            is Value -> kotlin
            is Boolean -> Bool(kotlin)
            is Int, is Long, is Short, is Byte -> Num(kotlin.toLong())
            is Double, is Float -> Num(BigDecimal(kotlin.toString()))
            is BigDecimal -> Num(kotlin)
            is BigInteger -> Num(kotlin)
            is String -> Str(kotlin)
            is Map<*, *> -> Obj(kotlin.map { (key, value) -> of(key) to of(value) })
            is Set<*> -> SetV(kotlin.map(::of))
            is Iterable<*> -> Arr(kotlin.map(::of))
            else -> throw IllegalArgumentException("a ${kotlin::class.qualifiedName} is not Kotlin data of a Value")
        }

        /**
         * The [Obj] of the [entries], as [of] gives it for a `Map` of the entries. A key and a value can be any Kotlin
         * data. If two entries have the same key, the last entry wins. Without entries, the object is empty.
         *
         * ```
         * val input = Value.of("user" to Value.of("name" to "alice", "roles" to setOf("viewer")), "method" to "GET")
         * ```
         */
        @JvmStatic
        fun of(vararg entries: Pair<Any?, Any?>): Obj = Obj(entries.map { (key, value) -> of(key) to of(value) })
    }
}

/**
 * Returns `v[key]` as Rego indexes it. Rego indexes an array by integer position and an object by key.
 * Rego indexes a set by membership, and the result is the key itself.
 * If there is no such element, returns null.
 * As in OPA, the text of an array index must be an integer without an exponent (see [Num.toInt64OrNull]):
 * `[1, 2][1.0]` is 2, but `[1, 2][1e0]` is undefined.
 */
fun Value.index(key: Value): Value? = when (this) {
    is Arr -> (key as? Num)?.toInt64OrNull()?.let { if (it in 0..<size) this[it.toInt()] else null }
    is Obj -> this[key]
    is SetV -> if (key in this) key else null
    else -> null
}
