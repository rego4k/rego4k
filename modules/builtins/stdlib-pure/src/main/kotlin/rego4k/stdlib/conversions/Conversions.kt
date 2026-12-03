package rego4k.stdlib.conversions

import java.math.BigDecimal
import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.stdlib.codepoints.mapCodePoints
import rego4k.stdlib.go.GoStrconv
import rego4k.stdlib.numbers.numberCheckError
import rego4k.values.*
import rego4k.optins.Rego4kVolatile

/** The conversion builtin `to_number`. */
object Conversions {
    /**
     * The number of the string [s], as OPA's `to_number` reads it: Go's `strconv.ParseFloat` must accept the string,
     * and the number keeps the string as its text. Thus `"+1"`, `"1_000"` and the hexadecimal `"0x1p-2"` are numbers.
     */
    @Rego4kVolatile fun parseNumber(s: String): Num {
        val bare = s.trimStart('+', '-').mapCodePoints(Character::toLowerCase)
        if (bare == "inf" || bare == "infinity" || bare == "nan")
            throw OperandTypeException("operand 1 must be valid number string but got string")
        val f = try { GoStrconv.parseFloat(s) } catch (e: GoStrconv.NumError) { throw BuiltinException(e.message!!) }
        numberCheckError(s)?.let { throw BuiltinException(it) }
        val value = if (GoStrconv.isHexFloat(s)) BigDecimal(f) else BigDecimal(s.replace("_", ""))
        return Num(value, s)
    }

    val all = listOf(
        Builtin.Pure("to_number", Type.function("value" to Type.anyOf(ScalarType.NULL, ScalarType.BOOLEAN, ScalarType.NUMBER, ScalarType.STRING), result = "num" to ScalarType.NUMBER), description = "Converts value of type string, null or boolean to number. Numeric strings converts to the corresponding number when possible. Null and boolean `false` converts to 0 and boolean `true` to 1. Numbers are returned without conversion.") { args ->
            when (val v = args[0]) {
                is Null -> Num.ZERO
                is Bool -> if (v.value) Num.ONE else Num.ZERO
                is Num -> v
                // Go's `strconv.ParseFloat` rejects a byte that is not UTF-8, and its message quotes the bytes.
                is Str -> if (v.isValidUtf8) parseNumber(v.value)
                    else throw BuiltinException("strconv.ParseFloat: parsing ${GoStrconv.quote(v.bytes())}: invalid syntax")
                else -> throw typeError(1, v, "null", "boolean", "number", "string")
            }
        },
    )
}
