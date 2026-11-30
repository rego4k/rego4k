package rego4k.stdlib.numbers

import rego4k.types.ScalarType
import rego4k.types.Type
import java.math.BigInteger
import java.math.RoundingMode
import rego4k.builtins.*
import rego4k.stdlib.go.GoFloat
import rego4k.values.*

/** The number builtins: arithmetic, rounding, ranges and `rand.intn`. `minus` also gives the difference of two sets, as in OPA. */
internal object Numbers {
    /** For integers, the result is exact. For other numbers, this uses Go's float64 arithmetic, as OPA does. */
    private fun arith(intOp: (BigInteger, BigInteger) -> BigInteger, floatOp: (GoFloat.F, GoFloat.F) -> GoFloat.F): (Num, Num) -> Num = { x, y ->
        val xi = x.toBigIntegerOrNull()
        val yi = y.toBigIntegerOrNull()
        if (xi != null && yi != null) Num(intOp(xi, yi))
        else Num(GoFloat.toDecimal(floatOp(GoFloat.of(x.value), GoFloat.of(y.value))))
    }
    val plus = arith(BigInteger::add, GoFloat::add)
    val times = arith(BigInteger::multiply, GoFloat::mul)

    private fun minus() = Builtin("minus", Type.function(Type.anyOf(ScalarType.NUMBER, Type.setOf(Type.ANY)), Type.anyOf(ScalarType.NUMBER, Type.setOf(Type.ANY)), result = Type.anyOf(ScalarType.NUMBER, Type.setOf(Type.ANY)))) { args ->
        val x = args[0]
        val y = args[1]
        when {
            x is Num && y is Num -> {
                val xi = x.toBigIntegerOrNull()
                val yi = y.toBigIntegerOrNull()
                if (xi != null && yi != null) Num(xi - yi)
                else Num(GoFloat.toDecimal(GoFloat.add(GoFloat.of(x.value), GoFloat.neg(GoFloat.of(y.value)))))
            }
            x is SetV && y is SetV -> SetV(x.filter { it !in y })
            x is Num || x is SetV -> throw typeError(2, y, x.typeName)
            else -> throw typeError(1, x, "number", "set")
        }
    }

    private fun divide() = Builtin("div", Type.function(ScalarType.NUMBER, ScalarType.NUMBER, result = ScalarType.NUMBER)) { args ->
        val x = args.num(0)
        val y = args.num(1)
        if (y.value.signum() == 0) throw BuiltinException("divide by zero")
        val xi = x.toBigIntegerOrNull()
        val yi = y.toBigIntegerOrNull()
        if (xi != null && yi != null && xi.mod(yi.abs()).signum() == 0) Num(xi / yi)
        else Num(GoFloat.toDecimal(GoFloat.quo(GoFloat.of(x.value), GoFloat.of(y.value))))
    }

    private fun rem() = Builtin("rem", Type.function(ScalarType.NUMBER, ScalarType.NUMBER, result = ScalarType.NUMBER)) { args ->
        val x = args.num(0)
        val y = args.num(1)
        val xi = x.toBigIntegerOrNull()
        val yi = y.toBigIntegerOrNull()
        if (xi == null || yi == null) throw BuiltinException("modulo on floating-point number")
        if (yi.signum() == 0) throw BuiltinException("modulo by zero")
        Num(xi.rem(yi))
    }

    private fun round(name: String, mode: RoundingMode) = Builtin(name, Type.function(ScalarType.NUMBER, result = ScalarType.NUMBER)) { args ->
        Num(args.num(0).value.setScale(0, mode))
    }

    val all = listOf(
        Builtin("plus", Type.function(ScalarType.NUMBER, ScalarType.NUMBER, result = ScalarType.NUMBER)) { args -> plus(args.num(0), args.num(1)) },
        minus(),
        Builtin("mul", Type.function(ScalarType.NUMBER, ScalarType.NUMBER, result = ScalarType.NUMBER)) { args -> times(args.num(0), args.num(1)) },
        divide(),
        rem(),
        Builtin("abs", Type.function(ScalarType.NUMBER, result = ScalarType.NUMBER)) { args -> Num(args.num(0).value.abs()) },
        round("round", RoundingMode.HALF_UP),
        round("ceil", RoundingMode.CEILING),
        round("floor", RoundingMode.FLOOR),
        Builtin("numbers.range", Type.function(ScalarType.NUMBER, ScalarType.NUMBER, result = Type.arrayOf(ScalarType.NUMBER))) { args ->
            val a = args.num(0).toBigIntegerOrNull() ?: throw OperandTypeException("operand 1 must be integer number but got floating-point number")
            val c = args.num(1).toBigIntegerOrNull() ?: throw OperandTypeException("operand 2 must be integer number but got floating-point number")
            val step = if (a <= c) BigInteger.ONE else BigInteger.ONE.negate()
            val out = ArrayList<Value>()
            var i = a
            while (if (step.signum() > 0) i <= c else i >= c) { out += Num(i); i += step }
            Arr(out)
        },
        Builtin("numbers.range_step", Type.function(ScalarType.NUMBER, ScalarType.NUMBER, ScalarType.NUMBER, result = Type.arrayOf(ScalarType.NUMBER))) { args ->
            val a = args.num(0).toBigIntegerOrNull() ?: throw OperandTypeException("operand 1 must be integer number but got floating-point number")
            val c = args.num(1).toBigIntegerOrNull() ?: throw OperandTypeException("operand 2 must be integer number but got floating-point number")
            val s = args.num(2).toBigIntegerOrNull() ?: throw OperandTypeException("operand 3 must be integer number but got floating-point number")
            if (s.signum() <= 0) throw BuiltinException("numbers.range_step: step must be a positive integer") // OPA repeats the name.
            val out = ArrayList<Value>()
            if (a <= c) { var i = a; while (i <= c) { out += Num(i); i += s } }
            else { var i = a; while (i >= c) { out += Num(i); i -= s } }
            Arr(out)
        },
        Builtin("rand.intn", Type.function(ScalarType.STRING, ScalarType.NUMBER, result = ScalarType.NUMBER)) { args ->
            val key = args.str(0)
            val n = Math.abs(args.int(1))
            // The absolute value of the smallest int64 is negative. Go's `rand.Intn` panics for it.
            if (n < 0) throw BuiltinException("invalid argument to Intn")
            memo.getOrPut(Triple("rand.intn", key, n)) {
                Num(if (n == 0L) 0 else java.util.concurrent.ThreadLocalRandom.current().nextLong(n))
            }
        },
    )
}
