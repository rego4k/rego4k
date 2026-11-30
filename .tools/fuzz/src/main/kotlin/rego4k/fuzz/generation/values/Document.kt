package rego4k.fuzz.generation.values

import rego4k.types.ArrayType
import rego4k.types.ObjectType
import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.values.Str
import kotlin.random.Random

/**
 * A JSON document of a program, for example the base data or the input. [json] is its text, and [type] is the exact
 * shape of its value: the type of an object has each key, and the type of an array has each element.
 * Thus the generator can make a ref that selects a value of the document.
 */
data class Document(val json: String, val type: Type) {
    companion object {
        /** Makes a random object, with values of at most [depth] levels. */
        fun obj(random: Random, literals: Literals, depth: Int): Document = Maker(random, literals).obj(depth)

        /** Makes a random value: a scalar, an array or an object, with at most [depth] levels. */
        fun value(random: Random, literals: Literals, depth: Int): Document = Maker(random, literals).value(depth)
    }

    private class Maker(private val random: Random, private val literals: Literals) {
        fun obj(depth: Int): Document {
            val members = List(random.nextInt(1, 4)) { literals.key() }.distinct().map { it to value(depth - 1) }
            return Document(
                members.joinToString(",", "{", "}") { (k, v) -> quote(k) + ":" + v.json },
                ObjectType(members.map { (k, v) -> Str(k) to v.type }, null),
            )
        }

        fun value(depth: Int): Document = when (random.nextInt(if (depth > 0) 7 else 5)) {
            0, 1 -> scalar(ScalarType.NUMBER)
            2 -> scalar(ScalarType.STRING)
            3 -> scalar(if (random.nextInt(5) == 0) ScalarType.NULL else ScalarType.BOOLEAN)
            4 -> array(List(random.nextInt(0, 4)) { scalar(ScalarType.NUMBER) })
            5 -> array(List(random.nextInt(1, 3)) { value(depth - 1) })
            else -> obj(depth)
        }

        private fun scalar(type: Type) = literals.of(type).let { Document(it.json, it.type) }

        private fun array(items: List<Document>) =
            Document(items.joinToString(",", "[", "]") { it.json }, ArrayType(items.map { it.type }, null))
    }
}
