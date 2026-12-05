package rego4k.http4k

import org.http4k.format.AutoMarshallingJson
import org.http4k.format.Json
import org.http4k.format.JsonType
import rego4k.sources.Node
import rego4k.sources.Source
import rego4k.values.Num
import rego4k.values.Str
import rego4k.values.Value

/**
 * The source of the JSON tree [node]. A node of the tree becomes a [Value] only when the policy reads it, so the record
 * of the reads has each part of the tree that the policy read.
 */
fun <NODE> Json<NODE>.source(node: NODE): Source {
    val nodes = HashMap<List<Value>, NODE?>()
    fun at(path: List<Value>): NODE? = if (path.isEmpty()) node else nodes.getOrPut(path) {
        val parent = at(path.dropLast(1)) ?: return@getOrPut null
        when (val key = path.last()) {
            is Str -> if (typeOf(parent) == JsonType.Object) fields(parent).firstOrNull { it.first == key.value }?.second else null
            is Num -> if (typeOf(parent) == JsonType.Array) key.toInt64OrNull()?.let { elements(parent).elementAtOrNull(it.toInt()) } else null
            else -> null
        }
    }
    return Source { path ->
        val found = at(path)
        when {
            found == null -> Node.Absent
            typeOf(found) == JsonType.Object -> Node.Object { fields(found).map { Str(it.first) }.toSet() }
            typeOf(found) == JsonType.Array -> Node.Array { elements(found).count() }
            else -> Node.Complete(toValue(found))
        }
    }
}

/**
 * The source of [value], as the JSON converter of the application writes it: Jackson, Gson, Moshi or Kondor. The
 * converter writes the whole object at once. To fetch a part only when the policy reads it, give it its own key in a
 * `FieldsSource`.
 *
 * ```
 * val input = FieldsSource(mapOf("user" to { Jackson.sourceOf(users.load(id)) }))
 * ```
 */
fun <NODE : Any> AutoMarshallingJson<NODE>.sourceOf(value: Any): Source = source(asJsonObject(value))
