package rego4k.stdlib.bits

import rego4k.types.ScalarType
import rego4k.types.Type
import java.math.BigInteger
import rego4k.builtins.*
import rego4k.values.*

/** The bit builtins: `bits.and`, `bits.or`, `bits.xor`, `bits.negate`, `bits.lsh` and `bits.rsh`. They accept only integers. */
object Bits {
    /** OPA's `BigIntOperand`: the argument [i] as an integer. */
    private fun integer(args: List<Value>, i: Int): BigInteger {
        val n = args[i] as? Num ?: throw typeError(i + 1, args[i], "integer")
        return n.toBigIntegerOrNull() ?: throw OperandTypeException("operand ${i + 1} must be integer number but got floating-point number")
    }

    /**
     * The count of a shift, as OPA's `UintOperand` gives it: the low 64 bits of [y], as a Go `uint`. A count of more
     * than [Int.MAX_VALUE] bits becomes [Int.MAX_VALUE]. For a right shift, the result is the same: 0 or -1.
     */
    private fun shiftCount(y: BigInteger): Int = y.and(UINT64_MASK).min(BigInteger.valueOf(Int.MAX_VALUE.toLong())).toInt()

    private val UINT64_MASK = BigInteger.ONE.shiftLeft(64) - BigInteger.ONE

    /** A builtin of two integers. [second] is OPA's name of the second argument. */
    private fun bitsOp(name: String, second: String, description: String, f: (BigInteger, BigInteger) -> BigInteger) =
        Builtin.Pure(name, Type.function("x" to ScalarType.NUMBER, second to ScalarType.NUMBER, result = "z" to ScalarType.NUMBER), description = description) { args ->
        val x = integer(args, 0)
        val y = integer(args, 1)
        Num(f(x, y))
    }

    val all = listOf(
        bitsOp("bits.and", "y", "Returns the bitwise \"AND\" of two integers.", BigInteger::and),
        bitsOp("bits.or", "y", "Returns the bitwise \"OR\" of two integers.", BigInteger::or),
        bitsOp("bits.xor", "y", "Returns the bitwise \"XOR\" (exclusive-or) of two integers.", BigInteger::xor),
        bitsOp("bits.lsh", "s", "Returns a new integer with its bits shifted `s` bits to the left.") { x, y -> if (y.signum() < 0) throw OperandTypeException("operand 2 must be an unsigned integer number but got a negative integer") else x.shiftLeft(shiftCount(y)) },
        bitsOp("bits.rsh", "s", "Returns a new integer with its bits shifted `s` bits to the right.") { x, y -> if (y.signum() < 0) throw OperandTypeException("operand 2 must be an unsigned integer number but got a negative integer") else x.shiftRight(shiftCount(y)) },
        Builtin.Pure("bits.negate", Type.function("x" to ScalarType.NUMBER, result = "z" to ScalarType.NUMBER), description = "Returns the bitwise negation (flip) of an integer.") { args ->
            Num(integer(args, 0).not())
        },
    )
}
