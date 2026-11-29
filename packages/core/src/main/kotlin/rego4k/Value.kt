package rego4k

import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.util.TreeMap
import java.util.TreeSet

/**
 * A Rego value. Values are immutable. They have a total order, which is the same as the OPA order:
 * null < boolean < number < string < array < object < set.
 */
sealed class Value : Comparable<Value> {
    internal abstract val sortOrder: Int

    override fun compareTo(other: Value): Int {
        if (this === other) return 0
        val c = sortOrder.compareTo(other.sortOrder)
        return if (c != 0) c else compareSameType(other)
    }

    internal abstract fun compareSameType(other: Value): Int

    /** The Rego type name, as `type_name` returns it. */
    abstract val typeName: String

    override fun toString(): String = Rego.format(this)
}

data object Null : Value() {
    override val sortOrder = 0
    override val typeName = "null"
    override fun compareSameType(other: Value) = 0
    override fun toString() = "null"
}

class Bool private constructor(val value: Boolean) : Value() {
    override val sortOrder = 1
    override val typeName = "boolean"
    override fun compareSameType(other: Value) = value.compareTo((other as Bool).value)
    override fun equals(other: Any?) = other is Bool && other.value == value
    override fun hashCode() = value.hashCode()
    override fun toString() = value.toString()

    companion object {
        val TRUE = Bool(true)
        val FALSE = Bool(false)
        operator fun invoke(value: Boolean) = if (value) TRUE else FALSE
    }
}

/**
 * A number with arbitrary precision. Equality is numeric: `1 == 1.0`.
 * If the number comes from source or JSON, [text] keeps the literal spelling.
 * The OPA `sprintf` builtin gives different output for `100` and `1e2`.
 */
class Num(value: BigDecimal, val text: String? = null) : Value() {
    val value: BigDecimal = value.stripTrailingZerosSafe()

    constructor(value: Int) : this(BigDecimal(value))
    constructor(value: Long) : this(BigDecimal(value))
    constructor(value: BigInteger) : this(BigDecimal(value))
    constructor(value: Double) : this(BigDecimal(value.toString()))

    override val sortOrder = 2
    override val typeName = "number"

    val isInteger: Boolean get() = value.scale() <= 0

    fun toBigIntegerOrNull(): BigInteger? = if (isInteger) value.toBigIntegerExact() else null
    fun toIntOrNull(): Int? = toBigIntegerOrNull()?.takeIf { it.bitLength() < 32 }?.toInt()
    fun toLongOrNull(): Long? = toBigIntegerOrNull()?.takeIf { it.bitLength() < 64 }?.toLong()

    override fun compareSameType(other: Value) = value.compareTo((other as Num).value)
    override fun equals(other: Any?) = other is Num && other.value.compareTo(value) == 0
    override fun hashCode() = value.hashCode()
    override fun toString(): String = format(value)

    companion object {
        val ZERO = Num(0)
        val ONE = Num(1)

        /** Formats the number as OPA prints it. An integer has all its digits, but an integer with more than 21 digits has exponent form. Other numbers have plain decimal form. */
        fun format(v: BigDecimal): String {
            if (v.signum() == 0) return "0"
            if (v.scale() <= 0) {
                return if (v.precision() - v.scale() > 21) v.toString().lowercase().replace("+", "")
                else v.toBigInteger().toString()
            }
            return v.toPlainString()
        }
    }
}

private fun BigDecimal.stripTrailingZerosSafe(): BigDecimal =
    if (signum() == 0) BigDecimal.ZERO else stripTrailingZeros()

class Str(val value: String) : Value() {
    override val sortOrder = 3
    override val typeName = "string"
    override fun compareSameType(other: Value) = compareCodePoints(value, (other as Str).value)
    override fun equals(other: Any?) = other is Str && other.value == value
    override fun hashCode() = value.hashCode()

    companion object {
        /** Compares strings by Unicode code point. This gives the same order as Go, which compares the UTF-8 bytes. */
        fun compareCodePoints(a: String, b: String): Int {
            var i = 0
            var j = 0
            while (i < a.length && j < b.length) {
                val ca = a.codePointAt(i)
                val cb = b.codePointAt(j)
                if (ca != cb) return ca.compareTo(cb)
                i += Character.charCount(ca)
                j += Character.charCount(cb)
            }
            return (a.length - i).compareTo(b.length - j)
        }
    }
}

class Arr(val items: List<Value>) : Value(), Iterable<Value> by items {
    constructor(vararg items: Value) : this(items.toList())

    override val sortOrder = 7
    override val typeName = "array"
    val size get() = items.size
    operator fun get(i: Int) = items[i]

    override fun compareSameType(other: Value) = compareLists(items, (other as Arr).items)
    override fun equals(other: Any?) = other is Arr && other.items == items
    override fun hashCode() = items.hashCode()

    companion object {
        val EMPTY = Arr(emptyList())
    }
}

/** A Rego object. A key can be any value. Iteration uses the key order. */
class Obj private constructor(private val map: TreeMap<Value, Value>) : Value() {
    override val sortOrder = 8
    override val typeName = "object"

    val size get() = map.size
    val keys: Set<Value> get() = map.keys
    val entries: Set<Map.Entry<Value, Value>> get() = map.entries
    operator fun get(key: Value): Value? = map[key]
    operator fun get(key: String): Value? = map[Str(key)]
    operator fun contains(key: Value) = map.containsKey(key)
    fun isEmpty() = map.isEmpty()
    fun toMap(): Map<Value, Value> = map

    fun with(key: Value, value: Value): Obj = Obj(TreeMap(map).apply { put(key, value) })
    fun without(key: Value): Obj = Obj(TreeMap(map).apply { remove(key) })

    override fun compareSameType(other: Value): Int {
        val a = map.entries.iterator()
        val b = (other as Obj).map.entries.iterator()
        while (a.hasNext() && b.hasNext()) {
            val x = a.next()
            val y = b.next()
            x.key.compareTo(y.key).let { if (it != 0) return it }
            x.value.compareTo(y.value).let { if (it != 0) return it }
        }
        return map.size.compareTo(other.map.size)
    }

    override fun equals(other: Any?) = other is Obj && other.map == map
    override fun hashCode() = map.hashCode()

    companion object {
        val EMPTY = Obj(TreeMap())
        operator fun invoke(entries: Iterable<Pair<Value, Value>>) = Obj(TreeMap<Value, Value>().apply { entries.forEach { put(it.first, it.second) } })
        operator fun invoke(map: Map<out Value, Value>) = Obj(TreeMap<Value, Value>(map))
        fun of(vararg entries: Pair<String, Value>) = Obj(entries.map { Str(it.first) to it.second })
    }
}

class SetV private constructor(private val set: TreeSet<Value>) : Value(), Iterable<Value> {
    override val sortOrder = 9
    override val typeName = "set"

    val size get() = set.size
    operator fun contains(v: Value) = set.contains(v)
    override fun iterator(): Iterator<Value> = set.iterator()
    fun toSet(): Set<Value> = set
    fun isEmpty() = set.isEmpty()

    override fun compareSameType(other: Value) = compareLists(set.toList(), (other as SetV).set.toList())
    override fun equals(other: Any?) = other is SetV && other.set == set
    override fun hashCode() = set.hashCode()

    companion object {
        val EMPTY = SetV(TreeSet())
        operator fun invoke(items: Iterable<Value>) = SetV(TreeSet<Value>().apply { addAll(items) })
        fun of(vararg items: Value) = SetV(items.asIterable())
    }
}

private fun compareLists(a: List<Value>, b: List<Value>): Int {
    for (i in 0 until minOf(a.size, b.size)) {
        val c = a[i].compareTo(b[i])
        if (c != 0) return c
    }
    return a.size.compareTo(b.size)
}

internal val MATH_CONTEXT: MathContext = MathContext.DECIMAL128

// Convenience constructors
fun Value.isTruthy() = this != Bool.FALSE
val String.rego: Str get() = Str(this)
val Int.rego: Num get() = Num(this)
val Boolean.rego: Bool get() = Bool(this)

/**
 * Returns `v[key]` as Rego indexes it. Rego indexes an array by integer position and an object by key.
 * Rego indexes a set by membership, and the result is the key itself.
 * If there is no such element, returns null.
 */
fun Value.index(key: Value): Value? = when (this) {
    is Arr -> (key as? Num)?.toIntOrNull()?.let { if (it >= 0 && it < size) this[it] else null }
    is Obj -> this[key]
    is SetV -> if (key in this) key else null
    else -> null
}
