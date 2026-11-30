package rego4k.stdlib.units

import rego4k.types.Type
import java.math.BigDecimal
import rego4k.builtins.*
import rego4k.values.*

/** The unit builtins: `units.parse` and `units.parse_bytes`. They parse amounts with SI and binary units, for example "10Ki". */
internal object Units {
    private fun parseUnits(s0: String, bytes: Boolean): BigDecimal {
        val what = if (bytes) "byte amount" else "amount"
        val s = s0.replace("\"", "")
        if (s.contains(' ')) throw BuiltinException("spaces not allowed in resource strings")
        var i = 0
        if (i < s.length && (s[i] == '-' || s[i] == '+')) i++
        while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
        // It is an exponent only if digits follow it: "10e" is 10 exa.
        if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
            var j = i + 1
            if (j < s.length && (s[j] == '-' || s[j] == '+')) j++
            if (j < s.length && s[j].isDigit()) { while (j < s.length && s[j].isDigit()) j++; i = j }
        }
        val numPart = s.substring(0, i)
        val unit = s.substring(i)
        if (numPart.isEmpty() || numPart == "-" || numPart == "+") throw BuiltinException("no $what provided")
        val n = try { BigDecimal(numPart) } catch (e: NumberFormatException) { throw BuiltinException("could not parse $what to a number") }
            catch (e: ArithmeticException) { throw BuiltinException("exponent too large") }
        if (Math.abs(n.precision().toLong() - n.scale() - 1) > 32768) throw BuiltinException("exponent too large")
        val u = unit.lowercase()
        val mult: BigDecimal = if (bytes) {
            when (u.removeSuffix("b").let { if (u == "b") "" else it }) {
                "" -> BigDecimal.ONE
                "k" -> BigDecimal(1000); "ki" -> BigDecimal(1024)
                "m" -> BigDecimal.TEN.pow(6); "mi" -> BigDecimal(2).pow(20)
                "g" -> BigDecimal.TEN.pow(9); "gi" -> BigDecimal(2).pow(30)
                "t" -> BigDecimal.TEN.pow(12); "ti" -> BigDecimal(2).pow(40)
                "p" -> BigDecimal.TEN.pow(15); "pi" -> BigDecimal(2).pow(50)
                "e" -> BigDecimal.TEN.pow(18); "ei" -> BigDecimal(2).pow(60)
                else -> throw BuiltinException("byte unit $unit not recognized")
            }
        } else if (unit == "m") BigDecimal("0.001")
        else when (u) {
            "" -> BigDecimal.ONE
            "k" -> BigDecimal(1000); "ki" -> BigDecimal(1024)
            "m" -> BigDecimal.TEN.pow(6); "mi" -> BigDecimal(2).pow(20)
            "g" -> BigDecimal.TEN.pow(9); "gi" -> BigDecimal(2).pow(30)
            "t" -> BigDecimal.TEN.pow(12); "ti" -> BigDecimal(2).pow(40)
            "p" -> BigDecimal.TEN.pow(15); "pi" -> BigDecimal(2).pow(50)
            "e" -> BigDecimal.TEN.pow(18); "ei" -> BigDecimal(2).pow(60)
            else -> throw BuiltinException("unit $unit not recognized")
        }
        val r = n.multiply(mult)
        return if (bytes) r.setScale(0, java.math.RoundingMode.FLOOR) else r
    }

    val all = listOf(
        Builtin("units.parse", Type.function(Type.STRING, result = Type.NUMBER)) { args -> Num(parseUnits(args.str(0), false)) },
        Builtin("units.parse_bytes", Type.function(Type.STRING, result = Type.NUMBER)) { args -> Num(parseUnits(args.str(0), true)) },
    )
}
