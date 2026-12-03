package rego4k.server.docs.descriptions

import rego4k.values.Bool
import rego4k.values.Obj
import rego4k.values.Value

/** A parameter of an operation: its [name], its [location] (`path`, `query` or `header`) and its [schema]. */
class Parameter(val name: String, val location: String, val required: Boolean, val description: String, val schema: Schema) {
    companion object {
        /** The parameter of the [json]. A reference names a schema of the [components]. */
        fun of(json: Value, components: Obj): Parameter {
            val fields = json.fields()
            return Parameter(fields["name"].text(), fields["in"].text(), fields["required"] == Bool(true), fields["description"].text(), Schema.of(fields["schema"], components))
        }
    }
}
