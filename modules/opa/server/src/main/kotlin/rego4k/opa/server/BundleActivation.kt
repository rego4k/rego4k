package rego4k.opa.server

import rego4k.bundles.Bundle

/**
 * How an [OpaServer] gives a bundle to the server before a call. OPA "activates" a bundle when it loads its policy and
 * its data. The default is [PolicyApiActivation]: OPA's Policy API and Data API. A server that owns its bundle, for
 * example rego4k's server, cannot load a policy through the Policy API, and needs another activation.
 */
fun interface BundleActivation {
    /**
     * Gives [bundle] to the server. The result removes the bundle from the server again when it closes. If the server
     * rejects the bundle, the function throws an [rego4k.opa.OpaException] with the errors of Rego.
     */
    fun activate(bundle: Bundle): AutoCloseable
}
