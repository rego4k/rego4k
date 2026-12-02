package rego4k.stdlib.bits

import rego4k.types.ScalarType
import rego4k.types.Type
import java.math.BigInteger
import rego4k.builtins.*
import rego4k.values.*

/** The bit builtins: `bits.and`, `bits.or`, `bits.xor`, `bits.negate`, `bits.lsh` and `bits.rsh`. They accept only integers. */
internal object Bits {
    /** OPA's `BigIntOperand`: the argument [i] as an integer. */
    private fun integer(args: List<Value>, i: Int): BigInteger {
        val n = args[i] as? Num ?: throw typeError(i + 1, args[i], "integer")
        return n.toBigIntegerOrNull() ?: throw OperandTypeException("operand ${i + 1} must be integer number but got floating-point number")
    }

    /** A builtin of two integers. [second] is OPA's name of the second argument. */
    private fun bitsOp(name: String, second: String, f: (BigInteger, BigInteger) -> BigInteger) =
        Builtin.Pure(name, Type.function("x" to ScalarType.NUMBER, second to ScalarType.NUMBER, result = "z" to ScalarType.NUMBER)) { args ->
        val x = integer(args, 0)
        val y = integer(args, 1)
        Num(f(x, y))
    }

    val all = listOf(
        bitsOp("bits.and", "y", BigInteger::and),
        bitsOp("bits.or", "y", BigInteger::or),
        bitsOp("bits.xor", "y", BigInteger::xor),
        bitsOp("bits.lsh", "s") { x, y -> if (y.signum() < 0) throw OperandTypeException("operand 2 must be an unsigned integer number but got a negative integer") else x.shiftLeft(y.toInt()) },
        bitsOp("bits.rsh", "s") { x, y -> if (y.signum() < 0) throw OperandTypeException("operand 2 must be an unsigned integer number but got a negative integer") else x.shiftRight(y.toInt()) },
        Builtin.Pure("bits.negate", Type.function("x" to ScalarType.NUMBER, result = "z" to ScalarType.NUMBER)) { args ->
            Num(integer(args, 0).not())
        },
    )
}
