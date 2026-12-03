package rego4k.bundles.gojson

import rego4k.encodings.JsonReader
import rego4k.values.*
import rego4k.optins.Rego4kVolatile

/**
 * A JSON value as Go's `encoding/json` reads it. An [Object] keeps all its members in the order of the text,
 * also two members whose keys differ only in case, or two members with the same key.
 * Go sets a struct field for each member in this order, so the order tells which member counts.
 * An [Obj] cannot keep this order, because it sorts its keys and keeps one value for each key.
 */
@Rego4kVolatile sealed interface GoJson {
    /** The place of the value in the text. Of two type errors, Go reports the error at the first place. */
    val offset: Int

    class Object(val members: List<Pair<String, GoJson>>, override val offset: Int) : GoJson

    class Array(val items: List<GoJson>, override val offset: Int) : GoJson

    /** A string, a number, `true`, `false` or `null`. */
    class Scalar(val value: Value, override val offset: Int) : GoJson

    /** The value as a [Value]. As in a Go map, the last member with a key counts. */
    fun value(): Value = when (this) {
        is Object -> Obj(members.map { (key, json) -> Str(key) to json.value() })
        is Array -> Arr(items.map { it.value() })
        is Scalar -> value
    }

    companion object {
        /**
         * The first JSON value in [text]. As in [JsonReader.parseFirst], the text after the value has no effect.
         * If the value is not valid JSON, this function throws a [JsonReader.JsonError].
         */
        fun parseFirst(text: String): GoJson {
            JsonReader.parseFirst(text)
            return Reader(text).value()
        }
    }

    /** Reads JSON text that [JsonReader] has found valid. [JsonReader] reads each string, number and literal. */
    private class Reader(private val text: String) {
        private var i = 0

        fun value(): GoJson {
            space()
            val start = i
            return when (text[i]) {
                '{' -> Object(elements('}') { (scalar() as Str).value.also { space(); i++ } to value() }, start)
                '[' -> Array(elements(']') { value() }, start)
                else -> Scalar(scalar(), start)
            }
        }

        /** The elements of an object or an array, up to [end]. [element] reads one element. */
        private fun <T> elements(end: Char, element: () -> T): List<T> {
            val elements = mutableListOf<T>()
            i++
            space()
            while (text[i] != end) {
                space()
                elements += element()
                space()
                if (text[i] == ',') i++
                space()
            }
            i++
            return elements
        }

        /** A string, a number or a literal. */
        private fun scalar(): Value {
            val start = i
            if (text[i] == '"') {
                i++
                while (text[i] != '"') i += if (text[i] == '\\') 2 else 1
                i++
            } else {
                while (i < text.length && text[i] !in ",:]} \t\r\n") i++
            }
            return JsonReader.parse(text.substring(start, i))
        }

        private fun space() {
            while (i < text.length && text[i] in " \t\r\n") i++
        }
    }
}
