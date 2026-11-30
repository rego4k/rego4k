package rego4k.fuzz.generation.values

import rego4k.types.Type
import kotlin.random.Random

/** Makes the scalar values of a program: numbers, strings, booleans and null. */
class Literals(private val random: Random) {
    fun number(): Literal = Literal.Number(random.nextInt(0, 4).toString())

    fun string(): Literal = Literal.Text(STRINGS.random(random))

    /** A key of an object in a document. A ref can select it with `.key`. */
    fun key(): String = KEYS.random(random)

    /** A scalar of [type]: [Type.NUMBER], [Type.STRING], [Type.BOOLEAN] or [Type.NULL]. */
    fun of(type: Type): Literal = when (type) {
        Type.NUMBER -> number()
        Type.STRING -> string()
        Type.BOOLEAN -> Literal.Keyword(random.nextBoolean().toString())
        else -> Literal.Keyword("null")
    }

    private companion object {
        val STRINGS = listOf("a", "b", "p", "q")
        val KEYS = listOf("a", "b", "c", "xs")
    }
}
