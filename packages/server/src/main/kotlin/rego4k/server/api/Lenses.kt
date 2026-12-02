package rego4k.server.api

import org.http4k.core.Body
import org.http4k.core.ContentType.Companion.APPLICATION_JSON
import org.http4k.lens.Path
import org.http4k.lens.string
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.decisions.bundles.BundleName

// The typed lenses of the API of the server. The bodies that hold a Rego document are rego4k `Value`s, with the JSON
// of core, as OPA reads and writes them with Go's `encoding/json`. The body of an error is in `errors.ErrorBody`.

/** The path of a document in `data`, for example `authz/allow`. See [DocumentPaths]. */
internal val documentPath = Path.of("path", "The path of the document in data, with / between its parts, for example authz/allow")

/** The name of a bundle in the path, for example `billing`. A path with a name that is not valid matches no route. */
internal val bundleName = Path.map(::BundleName, BundleName::value).of("name", "The name of a bundle, for example billing")

/** The body of a request of the Data API, read as OPA reads it (see [RequestBodies.data]). */
internal val dataRequest = Body.string(APPLICATION_JSON, "The input document: {\"input\": ...}")
    .map(RequestBodies::data, DataRequest::json).toLens()

/** The body of a request of the Query API, read as OPA reads it (see [RequestBodies.query]). */
internal val queryRequest = Body.string(APPLICATION_JSON, "The Rego query and the input document: {\"query\": \"...\", \"input\": ...}")
    .map(RequestBodies::query, QueryRequest::json).toLens()

/** The body of a response with a JSON document, for example `{"result": ...}`. A set is a JSON array, as in OPA. */
internal val document = Body.string(APPLICATION_JSON, "A JSON document")
    .map({ JsonReader.parse(it) }, { JsonWriter.write(it).toString() }).toLens()

/** The body of a signed decision: the JSON text of a DSSE envelope, as the signer wrote it. */
internal val envelope = Body.string(APPLICATION_JSON, "A DSSE envelope with an in-toto Statement v1 about the decision").toLens()
