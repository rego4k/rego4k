package rego4k.bundles.shaking.datafiles

import rego4k.encodings.JsonReader
import rego4k.values.Str
import rego4k.optins.Rego4kVolatile

/**
 * The text of the JSON document [json] with only the parts at [paths], or null if no part of [json] is at [paths].
 * [paths] are relative to the document. [json] must be valid JSON.
 *
 * The text of each kept value is the original text, so each number keeps its spelling (`1.0` stays `1.0`).
 * The function writes again only the objects above the kept values, with an indent of 2 spaces.
 * If a key occurs two times in an object, the last occurrence counts, as in OPA.
 *
 * ```
 * shakenJson("""{"admins": ["alice"], "limits": {"max": 3.0, "min": 1}}""", [["admins"], ["limits", "max"]])
 * // {
 * //   "admins": ["alice"],
 * //   "limits": {
 * //     "max": 3.0
 * //   }
 * // }
 * ```
 */
@Rego4kVolatile fun shakenJson(json: String, paths: List<List<String>>): String? =
    JsonSpans(json).run { shaken(value(), paths, "") }?.let { it + "\n" }

/** A JSON value in the text: the characters from [start] to [end] (exclusive). */
private class JsonSpan(val start: Int, val end: Int)

/** A member of a JSON object: the text of its key, the key as a string, and its value. */
private class Member(val keyText: String, val key: String, val value: JsonSpan)

/** Finds the spans of the values in the text [s] of a valid JSON document. */
private class JsonSpans(private val s: String) {
    private var i = 0

    fun shaken(value: JsonSpan, paths: List<List<String>>, indent: String): String? {
        if (paths.any { it.isEmpty() }) return s.substring(value.start, value.end)
        if (s[value.start] != '{') return null
        val members = members(value).associateBy { it.key }.values.sortedBy { it.value.start }
        val keys = paths.groupBy({ it.first() }, { it.drop(1) })
        val kept = members.mapNotNull { member ->
            keys[member.key]?.let { shaken(member.value, it, "$indent  ") }?.let { "$indent  ${member.keyText}: $it" }
        }
        return if (kept.isEmpty()) null else kept.joinToString(",\n", "{\n", "\n$indent}")
    }

    fun value(): JsonSpan {
        ws()
        val start = i
        when (s[i]) {
            '{', '[' -> {
                i++
                ws()
                while (s[i] != '}' && s[i] != ']') {
                    if (s[i] == ',' || s[i] == ':') i++
                    value()
                    ws()
                }
                i++
            }
            '"' -> string()
            else -> while (i < s.length && s[i] !in ",:]} \t\r\n") i++
        }
        return JsonSpan(start, i)
    }

    /** The members of the object at [obj]. */
    private fun members(obj: JsonSpan): List<Member> {
        i = obj.start + 1
        val members = mutableListOf<Member>()
        ws()
        while (s[i] != '}') {
            if (s[i] == ',') i++
            ws()
            val keyStart = i
            string()
            val keyText = s.substring(keyStart, i)
            ws()
            i++ // ':'
            members += Member(keyText, (JsonReader.parse(keyText) as Str).value, value())
            ws()
        }
        return members
    }

    private fun string() {
        i++
        while (s[i] != '"') i += if (s[i] == '\\') 2 else 1
        i++
    }

    private fun ws() {
        while (i < s.length && s[i] in " \t\r\n") i++
    }
}
