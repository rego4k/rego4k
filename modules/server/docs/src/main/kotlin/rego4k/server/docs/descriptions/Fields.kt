package rego4k.server.docs.descriptions

import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value

// The fields of the JSON of an OpenAPI description. If the description does not have a field, the field is empty.

/** The text of a string field, or an empty text. */
internal fun Value?.text(): String = (this as? Str)?.value ?: ""

/** The fields of an object field, or no fields. */
internal fun Value?.fields(): Obj = this as? Obj ?: Obj.EMPTY

/** The items of an array field, or no items. */
internal fun Value?.items(): List<Value> = (this as? Arr)?.items ?: emptyList()

/** The fields of an object field with their names, in the order of the names. */
internal fun Value?.named(): List<Pair<String, Value>> = fields().entries.map { it.key.text() to it.value }
