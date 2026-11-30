package rego4k.stdlib.bits

import rego4k.types.ScalarType
import rego4k.types.Type
import java.math.BigInteger
import rego4k.builtins.*
import rego4k.values.*

/** The bit builtins: `bits.and`, `bits.or`, `bits.xor`, `bits.negate`, `bits.lsh` and `bits.rsh`. They accept only integers. */
internal object Bits {
    private fun bitsOp(name: String, f: (BigInteger, BigInteger) -> BigInteger) = Builtin(name, Type.function(ScalarType.NUMBER, ScalarType.NUMBER, result = ScalarType.NUMBER)) { args ->
        val x = args.num(0).toBigIntegerOrNull() ?: throw OperandTypeException("operand 1 must be integer number but got floating-point number")
        val y = args.num(1).toBigIntegerOrNull() ?: throw OperandTypeException("operand 2 must be integer number but got floating-point number")
        Num(f(x, y))
    }

    val all = listOf(
        bitsOp("bits.and", BigInteger::and),
        bitsOp("bits.or", BigInteger::or),
        bitsOp("bits.xor", BigInteger::xor),
        bitsOp("bits.lsh") { x, y -> if (y.signum() < 0) throw OperandTypeException("operand 2 must be an unsigned integer number but got a negative integer") else x.shiftLeft(y.toInt()) },
        bitsOp("bits.rsh") { x, y -> if (y.signum() < 0) throw OperandTypeException("operand 2 must be an unsigned integer number but got a negative integer") else x.shiftRight(y.toInt()) },
        Builtin("bits.negate", Type.function(ScalarType.NUMBER, result = ScalarType.NUMBER)) { args ->
            Num(args.num(0).toBigIntegerOrNull()?.not() ?: throw OperandTypeException("operand 1 must be integer number but got floating-point number"))
        },
    )
}
