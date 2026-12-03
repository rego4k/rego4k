package rego4k.demo.bundles

import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.caches.RegoCache
import rego4k.demo.files.DemoFiles
import rego4k.httpsend.httpSend
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.server.bundles.HostedBundles
import rego4k.signing.verifier.bundles.BundleName
import rego4k.stdlib.stdlib
import rego4k.yaml.yaml

/**
 * The bundles of the demo. Each bundle is a directory next to this file, with its modules, its data files, its example
 * inputs (`examples/<name>.input.json`) and a `.manifest` with the [DemoMetadata]:
 * - `http-api`: RBAC for an HTTP API. It is the default bundle, so it also has the paths of OPA's API, for example
 *   `POST /v1/data/httpapi/authz/decision`.
 * - `kubernetes`: a validating admission webhook for pods.
 * - `documents`: a policy that filters the documents that a user can read.
 * - `change-windows`: a policy that reads the time with `time.now_ns`, a provided builtin.
 * - `expenses`: a policy that calls `http.send`. The [StaffDirectory] answers in memory.
 * - `orders`: a policy that uses a few rules of a shared library. Tree shaking removes the other rules.
 */
object DemoBundles {
    /**
     * The bundles, with OPA's builtins and an `http.send` that sends each request to the [StaffDirectory]. One `Rego`
     * with a `RegoCache` compiles the bundles and the modules of the debugger.
     */
    fun hosted(): HostedBundles = HostedBundles(
        Rego(Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml + Builtins.httpSend(StaffDirectory), cache = RegoCache()),
        { read("http-api") },
        listOf("kubernetes", "documents", "change-windows", "expenses", "orders").associate { BundleName(it) to { read(it) } },
    )

    /** The bundle in the directory [name], next to this file. */
    private fun read(name: String): Bundle = Bundle.read(DemoFiles.file("bundles/$name").toPath())
}
