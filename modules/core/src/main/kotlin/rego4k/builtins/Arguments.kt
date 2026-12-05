@file:JvmName("BuiltinArgs")

package rego4k.builtins

import rego4k.values.*

// The functions that a builtin uses to read its arguments. If an argument has the wrong type, they throw `OperandTypeException`.

fun typeError(pos: Int, got: Value, vararg expected: String): OperandTypeException =
    OperandTypeException(
        "operand $pos must be ${if (expected.size == 1) expected[0] else "one of {${expected.joinToString(", ")}}"} but got ${got.typeName}"
    )

/** OPA's `NewOperandElementErr`: an element of the collection [composite] is not [expected], for example "array of strings". */
fun elementError(pos: Int, composite: Value, got: Value, expected: String): OperandTypeException =
    OperandTypeException("operand $pos must be ${composite.typeName} of ${expected}s but got ${composite.typeName} containing ${got.typeName}")

fun List<Value>.num(i: Int): Num = this[i] as? Num ?: throw typeError(i + 1, this[i], "number")
fun List<Value>.str(i: Int): String = (this[i] as? Str)?.value ?: throw typeError(i + 1, this[i], "string")

/** A string operand as a [Str], for a builtin that reads or keeps the bytes of a string, as `concat` does. */
fun List<Value>.strValue(i: Int): Str = this[i] as? Str ?: throw typeError(i + 1, this[i], "string")

/** The bytes of a string operand, for a builtin that reads the bytes of a string, as `base64.encode` does (see [Str]). */
fun List<Value>.bytes(i: Int): ByteArray = strValue(i).bytes()
fun List<Value>.bool(i: Int): Boolean = (this[i] as? Bool)?.value ?: throw typeError(i + 1, this[i], "boolean")
fun List<Value>.arr(i: Int): Arr = this[i] as? Arr ?: throw typeError(i + 1, this[i], "array")
fun List<Value>.obj(i: Int): Obj = this[i] as? Obj ?: throw typeError(i + 1, this[i], "object")
fun List<Value>.set(i: Int): SetV = this[i] as? SetV ?: throw typeError(i + 1, this[i], "set")

/** An integer operand, as OPA's `builtins.IntOperand` reads it: a Go `int` of 64 bits, from the text of the number. */
fun List<Value>.int(i: Int): Long =
    num(i).toInt64OrNull() ?: throw OperandTypeException("operand ${i + 1} must be integer number but got floating-point number")
