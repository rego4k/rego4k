package rego4k.opa.server

import org.http4k.core.HttpHandler
import org.http4k.core.Method.DELETE
import org.http4k.core.Method.PUT
import rego4k.bundles.Bundle
import rego4k.opa.OpaException

/**
 * The [BundleActivation] that loads a bundle with OPA's REST API, through [http]. It does these steps:
 * 1. It puts each data file at its path of `data` (`PUT /v1/data/{path}`), the shorter paths first. A YAML file goes
 *    with the content type `application/x-yaml`.
 * 2. It puts each module with its path in the bundle as its ID (`PUT /v1/policies/{id}`). If a module needs a later
 *    module, for example a function of that module, OPA rejects it. Then the activation tries it again after the
 *    others. If no module of a round is accepted, it throws the errors of the first rejected module.
 *
 * When the result closes, the activation deletes the modules (`DELETE /v1/policies/{id}`), and replaces `data` with `{}`.
 * The Policy API ignores the roots of the manifest.
 */
class PolicyApiActivation(private val http: HttpHandler) : BundleActivation {
    override fun activate(bundle: Bundle): AutoCloseable {
        val loaded = mutableListOf<String>()
        val close = AutoCloseable { delete(loaded) }
        try {
            for ((name, files) in bundle.dataFiles.entries.sortedBy { it.key.dataPath.size }) for (file in files) {
                OpaHttp.send(http, PUT, "/v1/data" + OpaHttp.path(name.dataPath), file.text, if (name.isJson) "application/json" else "application/x-yaml")
            }
            var pending = bundle.modules.entries.toList()
            while (pending.isNotEmpty()) {
                val errors = mutableListOf<OpaException>()
                val rejected = pending.filter { (name, file) ->
                    try {
                        OpaHttp.send(http, PUT, "/v1/policies" + OpaHttp.path(name.value.split('/')), file.source, "text/plain")
                        loaded += name.value
                        false
                    } catch (e: OpaException) {
                        errors += e
                        true
                    }
                }
                if (rejected.size == pending.size) throw errors.first()
                pending = rejected
            }
        } catch (e: OpaException) {
            close.close()
            throw e
        }
        return close
    }

    /** Deletes the modules [ids], the later modules first, and replaces `data` with `{}`. */
    private fun delete(ids: List<String>) {
        for (id in ids.reversed()) OpaHttp.send(http, DELETE, "/v1/policies" + OpaHttp.path(id.split('/')), "")
        OpaHttp.send(http, PUT, "/v1/data", "{}")
    }
}
