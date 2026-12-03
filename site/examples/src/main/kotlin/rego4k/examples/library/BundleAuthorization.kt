package rego4k.examples.library

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.engines.standard
import rego4k.values.Value
import java.nio.file.Path

/** The authorization of a service whose policies are an OPA bundle: the directory or the `.tar.gz` file [bundlePath]. */
class BundleAuthorization(bundlePath: Path) {
    // example library-bundle
    private val rego = Rego.standard()
    private val bundle = Bundle.read(bundlePath)      // a directory or a .tar.gz file
    private val policy = bundle.compile(rego)
    val data = bundle.data(rego)                      // the data files of the bundle, as one document

    fun allowed(input: Value): Boolean = policy.allowed("data.authz.allow", input, data)
    // example end
}
