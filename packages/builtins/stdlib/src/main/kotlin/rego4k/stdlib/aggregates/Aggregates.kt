package rego4k.stdlib.aggregates

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.stdlib.numbers.Numbers
import rego4k.values.*

/**
 * The aggregate builtins: `count`, `sum`, `product`, `max`, `min` and `sort`.
 * This object also has `internal.member_2` and `internal.member_3`, the `in` operator. OPA has them in `topdown/aggregates.go`.
 */
internal object Aggregates {
    private fun numbers(args: List<Value>): List<Num> {
        val items: Iterable<Value> = when (val c = args[0]) {
            is Arr -> c.items
            is SetV -> c
            else -> throw typeError(1, c, "set", "array")
        }
        return items.map { it as? Num ?: throw OperandTypeException("operand 1 must be one of {set, array} containing numbers but got ${c(args[0])}") }
    }

    private fun c(v: Value) = v.typeName

    private fun sumOf(nums: List<Num>): Num {
        return nums.fold(Num.ZERO, Numbers.plus)
    }

    private fun productOf(nums: List<Num>): Num {
        return nums.fold(Num.ONE, Numbers.times)
    }

    private fun collection(args: List<Value>, i: Int): List<Value> = when (val c = args[i]) {
        is Arr -> c.items
        is SetV -> c.toList()
        else -> throw typeError(i + 1, c, "set", "array")
    }

    private fun memberOf(x: Value, coll: Value): Boolean = when (coll) {
        is Arr -> coll.items.contains(x)
        is SetV -> x in coll
        is Obj -> coll.entries.any { it.value == x }
        else -> false
    }

    val all = listOf(
        Builtin("count", Type.function(Type.anyOf(ScalarType.STRING, Type.arrayOf(Type.ANY), Type.objectOf(Type.ANY, Type.ANY), Type.setOf(Type.ANY)), result = ScalarType.NUMBER)) { args ->
            when (val c = args[0]) {
                is Arr -> Num(c.size)
                is Obj -> Num(c.size)
                is SetV -> Num(c.size)
                is Str -> Num(c.value.codePointCount(0, c.value.length))
                else -> throw typeError(1, c, "array", "object", "set", "string")
            }
        },
        Builtin("sum", Type.function(Type.anyOf(Type.arrayOf(ScalarType.NUMBER), Type.setOf(ScalarType.NUMBER)), result = ScalarType.NUMBER)) { args -> sumOf(numbers(args)) },
        Builtin("product", Type.function(Type.anyOf(Type.arrayOf(ScalarType.NUMBER), Type.setOf(ScalarType.NUMBER)), result = ScalarType.NUMBER)) { args -> productOf(numbers(args)) },
        Builtin("max", Type.function(Type.anyOf(Type.arrayOf(Type.ANY), Type.setOf(Type.ANY)), result = Type.ANY)) { args -> collection(args, 0).maxOrNull() },
        Builtin("min", Type.function(Type.anyOf(Type.arrayOf(Type.ANY), Type.setOf(Type.ANY)), result = Type.ANY)) { args -> collection(args, 0).minOrNull() },
        Builtin("sort", Type.function(Type.anyOf(Type.arrayOf(Type.ANY), Type.setOf(Type.ANY)), result = Type.arrayOf(Type.ANY))) { args -> Arr(collection(args, 0).sorted()) },
        Builtin("internal.member_2", Type.function(Type.ANY, Type.ANY, result = ScalarType.BOOLEAN)) { args -> Bool(memberOf(args[0], args[1])) },
        Builtin("internal.member_3", Type.function(Type.ANY, Type.ANY, Type.ANY, result = ScalarType.BOOLEAN)) { args ->
            val coll = args[2]
            Bool(coll.index(args[0])?.let { it == args[1] } ?: false)
        },
    )
}
