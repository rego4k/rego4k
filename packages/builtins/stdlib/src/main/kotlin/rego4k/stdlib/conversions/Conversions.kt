package rego4k.stdlib.conversions

import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.RegoText
import rego4k.values.*

/** The conversion builtin `to_number`. */
internal object Conversions {
    val all = listOf(
        Builtin("to_number", Type.function(Type.anyOf(Type.NULL, Type.BOOLEAN, Type.NUMBER, Type.STRING), result = Type.NUMBER)) { args ->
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
