package rego4k.stdlib

import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode
import rego4k.builtins.*
import rego4k.values.*
import rego4k.stdlib.go.GoFloat

internal object Operators {
    /** For integers, the result is exact. For other numbers, this uses Go's float64 arithmetic, as OPA does. */
    private fun arith(intOp: (BigInteger, BigInteger) -> BigInteger, floatOp: (GoFloat.F, GoFloat.F) -> GoFloat.F): (Num, Num) -> Num = { x, y ->
        val xi = x.toBigIntegerOrNull()
        val yi = y.toBigIntegerOrNull()
        if (xi != null && yi != null) Num(intOp(xi, yi))
        else Num(GoFloat.toDecimal(floatOp(GoFloat.of(x.value), GoFloat.of(y.value))))
    }
    val plus = arith(BigInteger::add, GoFloat::add)
    val times = arith(BigInteger::multiply, GoFloat::mul)

    private fun minus() = Builtin("minus", 2) { args ->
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

    private fun divide() = Builtin("div", 2) { args ->
        val x = args.num(0)
        val y = args.num(1)
        if (y.value.signum() == 0) throw BuiltinException("divide by zero")
        val xi = x.toBigIntegerOrNull()
        val yi = y.toBigIntegerOrNull()
        if (xi != null && yi != null && xi.mod(yi.abs()).signum() == 0) Num(xi / yi)
        else Num(GoFloat.toDecimal(GoFloat.quo(GoFloat.of(x.value), GoFloat.of(y.value))))
    }

    private fun rem() = Builtin("rem", 2) { args ->
        val x = args.num(0)
        val y = args.num(1)
        val xi = x.toBigIntegerOrNull()
        val yi = y.toBigIntegerOrNull()
        if (xi == null || yi == null) throw BuiltinException("modulo on floating-point number")
        if (yi.signum() == 0) throw BuiltinException("modulo by zero")
        Num(xi.rem(yi))
    }

    private fun cmp(name: String, f: (Int) -> Boolean) = Builtin(name, 2) { args -> Bool(f(args[0].compareTo(args[1]))) }

    private fun setOp(name: String, f: (SetV, SetV) -> SetV) = Builtin(name, 2) { args -> f(args.set(0), args.set(1)) }

    private fun round(name: String, mode: RoundingMode) = Builtin(name, 1) { args ->
        Num(args.num(0).value.setScale(0, mode))
    }

    private fun memberOf(x: Value, coll: Value): Boolean = when (coll) {
        is Arr -> coll.items.contains(x)
        is SetV -> x in coll
        is Obj -> coll.entries.any { it.value == x }
        else -> false
    }

    val all = listOf(
        Builtin("plus", 2) { args -> plus(args.num(0), args.num(1)) },
        minus(),
        Builtin("mul", 2) { args -> times(args.num(0), args.num(1)) },
        divide(),
        rem(),
        Builtin("equal", 2) { args -> Bool(args[0] == args[1]) },
        Builtin("neq", 2) { args -> Bool(args[0] != args[1]) },
        cmp("lt") { it < 0 },
        cmp("lte") { it <= 0 },
        cmp("gt") { it > 0 },
        cmp("gte") { it >= 0 },
        setOp("and") { a, c -> SetV(a.filter { it in c }) },
        setOp("or") { a, c -> SetV(a + c) },
        Builtin("internal.member_2", 2) { args -> Bool(memberOf(args[0], args[1])) },
        Builtin("internal.member_3", 3) { args ->
            val coll = args[2]
            Bool(coll.index(args[0])?.let { it == args[1] } ?: false)
        },
        Builtin("abs", 1) { args -> Num(args.num(0).value.abs()) },
        round("round", RoundingMode.HALF_UP),
        round("ceil", RoundingMode.CEILING),
        round("floor", RoundingMode.FLOOR),
        Builtin("numbers.range", 2) { args ->
            val a = args.num(0).toBigIntegerOrNull() ?: throw OperandTypeException("operand 1 must be integer number but got floating-point number")
            val c = args.num(1).toBigIntegerOrNull() ?: throw OperandTypeException("operand 2 must be integer number but got floating-point number")
            val step = if (a <= c) BigInteger.ONE else BigInteger.ONE.negate()
            val out = ArrayList<Value>()
            var i = a
            while (if (step.signum() > 0) i <= c else i >= c) { out += Num(i); i += step }
            Arr(out)
        },
        Builtin("numbers.range_step", 3) { args ->
            val a = args.num(0).toBigIntegerOrNull() ?: throw OperandTypeException("operand 1 must be integer number but got floating-point number")
            val c = args.num(1).toBigIntegerOrNull() ?: throw OperandTypeException("operand 2 must be integer number but got floating-point number")
            val s = args.num(2).toBigIntegerOrNull() ?: throw OperandTypeException("operand 3 must be integer number but got floating-point number")
            if (s.signum() <= 0) throw BuiltinException("step must be a positive integer")
            val out = ArrayList<Value>()
            if (a <= c) { var i = a; while (i <= c) { out += Num(i); i += s } }
            else { var i = a; while (i >= c) { out += Num(i); i -= s } }
            Arr(out)
        },
    ).associateBy { it.name }.values.toList()
}
