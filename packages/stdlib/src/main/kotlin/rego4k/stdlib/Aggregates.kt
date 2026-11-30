package rego4k.stdlib

import rego4k.builtins.*
import rego4k.values.RegoText
import rego4k.values.*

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
        return nums.fold(Num.ZERO, Operators.plus)
    }

    private fun productOf(nums: List<Num>): Num {
        return nums.fold(Num.ONE, Operators.times)
    }

    private fun collection(args: List<Value>, i: Int): List<Value> = when (val c = args[i]) {
        is Arr -> c.items
        is SetV -> c.toList()
        else -> throw typeError(i + 1, c, "set", "array")
    }

    val all = listOf(
        Builtin("count", 1) { args ->
            when (val c = args[0]) {
                is Arr -> Num(c.size)
                is Obj -> Num(c.size)
                is SetV -> Num(c.size)
                is Str -> Num(c.value.codePointCount(0, c.value.length))
                else -> throw typeError(1, c, "array", "object", "set", "string")
            }
        },
        Builtin("sum", 1) { args -> sumOf(numbers(args)) },
        Builtin("product", 1) { args -> productOf(numbers(args)) },
        Builtin("max", 1) { args -> collection(args, 0).maxOrNull() },
        Builtin("min", 1) { args -> collection(args, 0).minOrNull() },
        Builtin("sort", 1) { args -> Arr(collection(args, 0).sorted()) },
    )
}

internal object Types {
    private fun isType(name: String, f: (Value) -> Boolean) = Builtin(name, 1) { args -> Bool(f(args[0])) }

    val all = listOf(
        isType("is_number") { it is Num },
        isType("is_string") { it is Str },
        isType("is_boolean") { it is Bool },
        isType("is_array") { it is Arr },
        isType("is_set") { it is SetV },
        isType("is_object") { it is Obj },
        isType("is_null") { it is Null },
        Builtin("type_name", 1) { args -> Str(args[0].typeName) },
        Builtin("to_number", 1) { args ->
            when (val v = args[0]) {
                is Null -> Num.ZERO
                is Bool -> if (v.value) Num.ONE else Num.ZERO
                is Num -> v
                is Str -> {
                    val s = v.value
                    val bare = s.lowercase().trimStart('+', '-')
                    if (bare == "inf" || bare == "infinity" || bare == "nan")
                        throw OperandTypeException("operand 1 must be a valid number string but got ${RegoText.quote(s)}")
                    if (s.isEmpty() || s.startsWith("0x") || s.startsWith("0X") || s.contains('_'))
                        throw BuiltinException("strconv.ParseFloat: parsing ${RegoText.quote(s)}: invalid syntax")
                    try {
                        Num(java.math.BigDecimal(s.removePrefix("+")), s.removePrefix("+"))
                    } catch (e: NumberFormatException) {
                        throw BuiltinException("strconv.ParseFloat: parsing ${RegoText.quote(s)}: invalid syntax")
                    }
                }
                else -> throw typeError(1, v, "null", "boolean", "number", "string")
            }
        },
    )
}
