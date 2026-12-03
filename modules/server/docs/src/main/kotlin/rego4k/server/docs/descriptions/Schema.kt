package rego4k.server.docs.descriptions

import rego4k.values.Obj
import rego4k.values.Value

/**
 * The schema of a value: its [type] (for example `string`, `array` or `object`), the schema of the [items] of an array,
 * and the [properties] of an object. The page shows the schema of the components in place of a reference to it.
 */
class Schema(val type: String, val items: Schema?, val properties: Map<String, Schema>) {
    /** The type as text, for example `array of string`. */
    val text: String get() = if (items == null) type else "$type of ${items.text}"

    /** The properties of the object, or of the items of the array. */
    val members: Map<String, Schema> get() = items?.members ?: properties

    companion object {
        /** The schema of the [json]. A reference names a schema of the [components]. */
        fun of(json: Value?, components: Obj): Schema = of(json, components, emptySet())

        // A reference inside the schema that it names stays a reference. Its type is the name of the schema.
        private fun of(json: Value?, components: Obj, names: Set<String>): Schema {
            val fields = json.fields()
            val name = fields["\$ref"].text().removePrefix("#/components/schemas/")
            return when {
                name in names -> Schema(name, null, emptyMap())
                name.isNotEmpty() -> of(components[name], components, names + name)
                else -> Schema(
                    fields["type"].text().ifEmpty { "any" },
                    fields["items"]?.let { of(it, components, names) },
                    fields["properties"].named().associate { (property, schema) -> property to of(schema, components, names) },
                )
            }
        }
    }
}
