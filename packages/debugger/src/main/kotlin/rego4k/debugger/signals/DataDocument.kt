package rego4k.debugger.signals

import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.values.Obj
import rego4k.values.Value

/**
 * The data document of the data [files], as in a bundle: the JSON document of each file at the path of its directory.
 * Two objects at the same path merge. If two files give other values at the same path, or a file is not JSON, the
 * function throws an [IllegalArgumentException].
 *
 * ```text
 * data.json            {"admins": ["admin"]}
 * billing/data.json    {"limit": 100}            the document is {"admins": ["admin"], "billing": {"limit": 100}}
 * ```
 */
fun dataDocument(files: List<SourceFile>): Obj = files.filter { it.isData }.fold(Obj.EMPTY) { data, file ->
    val document = try {
        JsonReader.parse(file.text)
    } catch (e: JsonReader.JsonError) {
        throw IllegalArgumentException("${file.name} is not JSON: ${e.message}")
    }
    val placed = file.folder.foldRight(document) { key, v -> Obj.of(key to v) } as? Obj
        ?: throw IllegalArgumentException("${file.name} must hold a JSON object")
    merge(data, placed, file.name) as Obj
}

/**
 * The JSON [text] in the pretty form of `JsonWriter`, with an indent of 2 spaces. A number keeps its text. A text that
 * is not JSON, or that is empty, stays as it is.
 */
fun prettyJson(text: String): String = try {
    if (text.isBlank()) text else JsonWriter.pretty(JsonReader.parse(text), "", "  ")
} catch (_: JsonReader.JsonError) {
    text
}

/** The merge of the documents [a] and [b] of the file [name]: two objects merge their keys. Other values must not meet. */
private fun merge(a: Value, b: Value, name: String): Value {
    if (a !is Obj || b !is Obj) throw IllegalArgumentException("$name gives a value at a path where another data file has a value")
    return b.entries.fold(a) { merged, (key, value) -> merged.with(key, merged[key]?.let { merge(it, value, name) } ?: value) }
}
