package rego4k.server.docs.descriptions

import rego4k.values.Obj
import rego4k.values.Value

/** A body of a request or of a response: its [contentType], its [schema], and its [example] if the description has one. */
class MediaType(val contentType: String, val schema: Schema, val example: Value?) {
    companion object {
        /** The bodies of the `content` field [json]. A reference names a schema of the [components]. */
        fun all(json: Value?, components: Obj): List<MediaType> = json.named().map { (contentType, media) ->
            MediaType(contentType, Schema.of(media.fields()["schema"], components), media.fields()["example"])
        }
    }
}
