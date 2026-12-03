package rego4k.server.docs.descriptions

import rego4k.values.Obj
import rego4k.values.Value

/** A response of an operation: its [status] (for example `200`), its [description] and its [bodies]. */
class ApiResponse(val status: String, val description: String, val bodies: List<MediaType>) {
    companion object {
        /** The response with the [status] in the [json]. A reference names a schema of the [components]. */
        fun of(status: String, json: Value, components: Obj): ApiResponse =
            ApiResponse(status, json.fields()["description"].text(), MediaType.all(json.fields()["content"], components))
    }
}
