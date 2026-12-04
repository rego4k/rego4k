package rego4k.stdlib.numbers

import rego4k.types.ScalarType
import rego4k.types.Type
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import rego4k.builtins.*
import rego4k.stdlib.go.GoFloat
import rego4k.values.*
import rego4k.optins.Rego4kVolatile

/** The number builtins: arithmetic, rounding and ranges. `minus` also gives the difference of two sets, as in OPA. */
object Numbers {
    /** The `big.Float` that OPA reads from the text of [n]. The text `-0` or `-0.0` gives a negative zero. */
    @Rego4kVolatile fun float(n: Num): GoFloat.F = GoFloat.of(n.value).copy(neg = n.text.startsWith('-'))

    /**
     * The number that OPA makes of a `big.Float` with a mantissa of [prec] bits (`FloatToNumber`). It has the shortest
     * decimal that rounds back to [f]. A negative zero has the text `-0`.
     */
    @Rego4kVolatile fun number(f: GoFloat.F, prec: Int = GoFloat.PREC): Num =
        if (f.neg && f.m.signum() == 0) Num(BigDecimal.ZERO, "-0") else Num(GoFloat.toDecimal(f, prec))

    /** OPA's `smallInt`: the int64 of the text of [n], if it is in the int32 window. */
    private fun smallInt(n: Num): Long? = n.toInt64OrNull()?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }

    /** For integers, the result is exact. For other numbers, this uses Go's `big.Float` arithmetic, as OPA does. */
    private fun arith(intOp: (BigInteger, BigInteger) -> BigInteger, floatOp: (GoFloat.F, GoFloat.F) -> GoFloat.F): (Num, Num) -> Num = { x, y ->
        val xi = x.toBigIntegerOrNull()
        val yi = y.toBigIntegerOrNull()
        if (xi != null && yi != null) Num(intOp(xi, yi))
        else number(floatOp(float(x), float(y)))
    }
    @Rego4kVolatile val plus = arith(BigInteger::add, GoFloat::add)
    @Rego4kVolatile val times = arith(BigInteger::multiply, GoFloat::mul)

    private fun minus() = Builtin.Pure("minus", Type.function("x" to Type.anyOf(ScalarType.NUMBER, Type.setOf(Type.ANY)), "y" to Type.anyOf(ScalarType.NUMBER, Type.setOf(Type.ANY)), result = "z" to Type.anyOf(ScalarType.NUMBER, Type.setOf(Type.ANY))), description = "Minus subtracts the second number from the first number or computes the difference between two sets.") { args ->
        val x = args[0]
        val y = args[1]
        when {
            x is Num && y is Num -> {
                val xi = x.toBigIntegerOrNull()
                val yi = y.toBigIntegerOrNull()
                if (xi != null && yi != null) Num(xi - yi)
                else number(GoFloat.add(float(x), GoFloat.neg(float(y))))
            }
            x is SetV && y is SetV -> SetV(x.filter { it !in y })
            x !is Num && x !is SetV -> throw typeError(1, x, "number", "set")
            // As in OPA, operand 2 must be a set only if it is a number.
            y is Num -> throw typeError(2, y, "set")
            else -> throw typeError(2, y, "number")
        }
    }

    private fun divide() = Builtin.Pure("div", Type.function("x" to ScalarType.NUMBER, "y" to ScalarType.NUMBER, result = "z" to ScalarType.NUMBER), description = "Divides the first number by the second number.") { args ->
        val x = args.num(0)
        val y = args.num(1)
        if (y.value.signum() == 0) throw BuiltinException("divide by zero")
        // As in OPA, only a quotient of small ints is exact. A zero dividend gives a float, because its quotient can be -0.
        val xs = smallInt(x)
        val ys = smallInt(y)
        if (xs != null && ys != null && xs != 0L && xs % ys == 0L) Num(xs / ys)
        else number(GoFloat.quo(float(x), float(y)))
    }

    private fun rem() = Builtin.Pure("rem", Type.function("x" to ScalarType.NUMBER, "y" to ScalarType.NUMBER, result = "z" to ScalarType.NUMBER), description = "Returns the remainder for of `x` divided by `y`, for `y != 0`.") { args ->
        val x = args.num(0)
        val y = args.num(1)
        val xi = x.toBigIntegerOrNull()
        val yi = y.toBigIntegerOrNull()
        if (xi == null || yi == null) throw BuiltinException("modulo on floating-point number")
        if (yi.signum() == 0) throw BuiltinException("modulo by zero")
        Num(xi.rem(yi))
    }

    /**
     * A builtin with one number (`arithUnary` in OPA). An int in the int32 window gives [small]. OPA reads another
     * number as a `big.Float` with a 64-bit mantissa, so it rounds a large number, and gives [large] of that value.
     *
     * ```rego
     * abs(-3)                          # 3
     * abs(12345678901234567890123)     # 12345678901234567890000
     * ```
     */
    private fun unary(name: String, description: String, small: (Long) -> Long, large: (GoFloat.F) -> Num) =
        Builtin.Pure(name, Type.function("x" to ScalarType.NUMBER, result = "y" to ScalarType.NUMBER), description = description) { args ->
            val n = args.num(0)
            smallInt(n)?.let { Num(small(it)) } ?: large(float(n))
        }

    /** A rounding builtin: [mode] rounds the exact value of the `big.Float` to an integer, and gives a positive zero, as Go's `big.Float.Int` does. */
    private fun round(name: String, mode: RoundingMode, description: String) =
        unary(name, description, { it }) { f -> Num(GoFloat.toDecimalExact(f).setScale(0, mode)) }

    /** OPA's `round`: it adds 0.5 away from zero with a 64-bit mantissa, and then rounds toward zero. */
    private fun roundHalfAwayFromZero(f: GoFloat.F): Num {
        val half = GoFloat.of(BigDecimal("0.5")).copy(neg = f.neg)
        return Num(GoFloat.toDecimalExact(GoFloat.add(f, half)).setScale(0, RoundingMode.DOWN))
    }

    val all = listOf(
        Builtin.Pure("plus", Type.function("x" to ScalarType.NUMBER, "y" to ScalarType.NUMBER, result = "z" to ScalarType.NUMBER), description = "Plus adds two numbers together.") { args -> plus(args.num(0), args.num(1)) },
        minus(),
        Builtin.Pure("mul", Type.function("x" to ScalarType.NUMBER, "y" to ScalarType.NUMBER, result = "z" to ScalarType.NUMBER), description = "Multiplies two numbers.") { args -> times(args.num(0), args.num(1)) },
        divide(),
        rem(),
        unary("abs", "Returns the number without its sign.", { Math.abs(it) }) { f -> number(f.copy(neg = false)) },
        unary("round", "Rounds the number to the nearest integer.", { it }, ::roundHalfAwayFromZero),
        round("ceil", RoundingMode.CEILING, "Rounds the number _up_ to the nearest integer."),
        round("floor", RoundingMode.FLOOR, "Rounds the number _down_ to the nearest integer."),
        Builtin.Pure("numbers.range", Type.function("a" to ScalarType.NUMBER, "b" to ScalarType.NUMBER, result = "range" to Type.arrayOf(ScalarType.NUMBER)), description = "Returns an array of numbers in the given (inclusive) range. If `a==b`, then `range == [a]`; if `a > b`, then `range` is in descending order.") { args ->
            val a = args.num(0).toBigIntegerOrNull() ?: throw OperandTypeException("operand 1 must be integer number but got floating-point number")
            val c = args.num(1).toBigIntegerOrNull() ?: throw OperandTypeException("operand 2 must be integer number but got floating-point number")
            val step = if (a <= c) BigInteger.ONE else BigInteger.ONE.negate()
            meter.spend(rangeSize(a, c, BigInteger.ONE))
            val out = ArrayList<Value>()
            var i = a
            while (if (step.signum() > 0) i <= c else i >= c) { out += Num(i); i += step }
            Arr(out)
        },
        Builtin.Pure("numbers.range_step", Type.function("a" to ScalarType.NUMBER, "b" to ScalarType.NUMBER, "step" to ScalarType.NUMBER, result = "range" to Type.arrayOf(ScalarType.NUMBER)),
            description = "Returns an array of numbers in the given (inclusive) range incremented by a positive step.\n" +
                "\tIf \"a==b\", then \"range == [a]\"; if \"a > b\", then \"range\" is in descending order.\n" +
                "\tIf the provided \"step\" is less then 1, an error will be thrown.\n" +
                "\tIf \"b\" is not in the range of the provided \"step\", \"b\" won't be included in the result.\n" +
                "\t",
        ) { args ->
            val a = args.num(0).toBigIntegerOrNull() ?: throw OperandTypeException("operand 1 must be integer number but got floating-point number")
            val c = args.num(1).toBigIntegerOrNull() ?: throw OperandTypeException("operand 2 must be integer number but got floating-point number")
            val s = args.num(2).toBigIntegerOrNull() ?: throw OperandTypeException("operand 3 must be integer number but got floating-point number")
            if (s.signum() <= 0) throw BuiltinException("numbers.range_step: step must be a positive integer") // OPA repeats the name.
            meter.spend(rangeSize(a, c, s))
            val out = ArrayList<Value>()
            if (a <= c) { var i = a; while (i <= c) { out += Num(i); i += s } }
            else { var i = a; while (i >= c) { out += Num(i); i -= s } }
            Arr(out)
        },
    )
}

/**
 * The number of items of the range from [a] to [b] with the positive [step], for the budget of the query. The
 * result is at most `Int.MAX_VALUE`, because an array cannot hold more items.
 */
private fun rangeSize(a: BigInteger, b: BigInteger, step: BigInteger): Long =
    ((a - b).abs() / step + BigInteger.ONE).min(BigInteger.valueOf(Int.MAX_VALUE.toLong())).toLong()
