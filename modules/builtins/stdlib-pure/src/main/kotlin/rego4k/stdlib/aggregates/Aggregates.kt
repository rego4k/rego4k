package rego4k.stdlib.aggregates

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.stdlib.go.GoFloat
import rego4k.stdlib.numbers.Numbers
import java.math.BigDecimal
import java.math.BigInteger
import rego4k.values.*
import rego4k.optins.Rego4kVolatile

/**
 * The aggregate builtins: `count`, `sum`, `product`, `max`, `min` and `sort`.
 * This object also has `internal.member_2` and `internal.member_3`, the `in` operator. OPA has them in `topdown/aggregates.go`.
 */
object Aggregates {
    private fun numbers(args: List<Value>): List<Num> {
        val items: Iterable<Value> = when (val c = args[0]) {
            is Arr -> c.items
            is SetV -> c
            else -> throw typeError(1, c, "set", "array")
        }
        return items.map { it as? Num ?: throw elementError(1, args[0], it, "number") }
    }

    /**
     * The result of `sum`: the sum of [nums], with the arithmetic of OPA. If all the numbers are integers, the sum is
     * exact. If not, OPA adds all the numbers as `big.Float`s with a 64-bit mantissa.
     */
    @Rego4kVolatile fun sumOf(nums: List<Num>): Num {
        integers(nums)?.let { return Num(it.fold(BigInteger.ZERO, BigInteger::add)) }
        return Numbers.number(nums.fold(GoFloat.of(BigDecimal.ZERO)) { sum, n -> GoFloat.add(sum, Numbers.float(n)) })
    }

    /**
     * The result of `product`: the product of [nums], with the arithmetic of OPA. If all the numbers are integers, the
     * product is exact. If not, OPA multiplies all the numbers into `big.NewFloat(1)`, which has a 53-bit mantissa.
     * Thus `product([3, 0.1, 3])` is `0.8999999999999999`, as with a `float64`.
     */
    @Rego4kVolatile fun productOf(nums: List<Num>): Num {
        integers(nums)?.let { return Num(it.fold(BigInteger.ONE, BigInteger::multiply)) }
        val one = GoFloat.of(BigDecimal.ONE, FLOAT64_PREC)
        return Numbers.number(nums.fold(one) { product, n -> GoFloat.mul(product, Numbers.float(n), FLOAT64_PREC) }, FLOAT64_PREC)
    }

    /**
     * The result of `max`: the largest of [values], or null if there are none. Of equal values, the last one wins, as in
     * OPA. Thus `max([-0.0, -1, -0])` is `-0`. A set has no equal values.
     */
    @Rego4kVolatile fun maxOf(values: List<Value>): Value? = values.reduceOrNull { m, x -> if (m <= x) x else m }

    /**
     * The result of `min`: the smallest of [values], or null if there are none. Of equal values, the last one wins, as in
     * OPA. Thus `min([-0, 0, 3])` is `0`.
     */
    @Rego4kVolatile fun minOf(values: List<Value>): Value? = values.reduceOrNull { m, x -> if (m >= x) x else m }

    /** The integers of [nums], or null if a number is not an integer (`exactIntAccumulate` in OPA). */
    private fun integers(nums: List<Num>): List<BigInteger>? = nums.map { it.toBigIntegerOrNull() ?: return null }

    /** The precision of the mantissa of a `float64`, and of `big.NewFloat`. */
    private const val FLOAT64_PREC = 53

    private fun collection(args: List<Value>, i: Int): List<Value> = when (val c = args[i]) {
        is Arr -> c.items
        is SetV -> c.toList()
        else -> throw typeError(i + 1, c, "set", "array")
    }

    /** The result of `x in coll`: tells if [x] is an element of an array or a set, or a value of an object. Another [coll] gives false. */
    @Rego4kVolatile fun memberOf(x: Value, coll: Value): Boolean = when (coll) {
        is Arr -> coll.items.contains(x)
        is SetV -> x in coll
        is Obj -> coll.entries.any { it.value == x }
        else -> false
    }

    val all = listOf(
        Builtin.Pure("count", Type.function("collection" to Type.anyOf(ScalarType.STRING, Type.arrayOf(Type.ANY), Type.objectOf(Type.ANY, Type.ANY), Type.setOf(Type.ANY)), result = "n" to ScalarType.NUMBER), description = "Count takes a collection or string and returns the number of elements (or characters) in it.") { args ->
            when (val c = args[0]) {
                is Arr -> Num(c.size)
                is Obj -> Num(c.size)
                is SetV -> Num(c.size)
                is Str -> Num(c.value.codePointCount(0, c.value.length))
                else -> throw typeError(1, c, "array", "object", "set", "string")
            }
        },
        Builtin.Pure("sum", Type.function("collection" to Type.anyOf(Type.arrayOf(ScalarType.NUMBER), Type.setOf(ScalarType.NUMBER)), result = "n" to ScalarType.NUMBER), description = "Sums elements of an array or set of numbers.") { args -> sumOf(numbers(args)) },
        Builtin.Pure("product", Type.function("collection" to Type.anyOf(Type.arrayOf(ScalarType.NUMBER), Type.setOf(ScalarType.NUMBER)), result = "n" to ScalarType.NUMBER), description = "Multiplies elements of an array or set of numbers") { args -> productOf(numbers(args)) },
        Builtin.Pure("max", Type.function("collection" to Type.anyOf(Type.arrayOf(Type.ANY), Type.setOf(Type.ANY)), result = "n" to Type.ANY), description = "Returns the maximum value in a collection.") { args -> maxOf(collection(args, 0)) },
        Builtin.Pure("min", Type.function("collection" to Type.anyOf(Type.arrayOf(Type.ANY), Type.setOf(Type.ANY)), result = "n" to Type.ANY), description = "Returns the minimum value in a collection.") { args -> minOf(collection(args, 0)) },
        Builtin.Pure("sort", Type.function("collection" to Type.anyOf(Type.arrayOf(Type.ANY), Type.setOf(Type.ANY)), result = "n" to Type.arrayOf(Type.ANY)), description = "Returns a sorted array.") { args -> Arr(collection(args, 0).sorted()) },
        Builtin.Pure("internal.member_2", Type.function(Type.ANY, Type.ANY, result = ScalarType.BOOLEAN)) { args -> Bool(memberOf(args[0], args[1])) },
        Builtin.Pure("internal.member_3", Type.function(Type.ANY, Type.ANY, Type.ANY, result = ScalarType.BOOLEAN)) { args ->
            val coll = args[2]
            Bool(coll.index(args[0])?.let { it == args[1] } ?: false)
        },
    )
}
