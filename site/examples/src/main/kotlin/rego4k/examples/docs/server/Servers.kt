package rego4k.examples.docs.server

import org.http4k.core.Filter
import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.caches.RegoCache
import rego4k.engines.standard
import rego4k.server.DecisionServer
import rego4k.server.bundles.HostedBundles
import rego4k.server.docs.ApiDocs
import rego4k.server.opa.OpaApi
import rego4k.server.shaking.TreeShaking
import rego4k.signing.verifier.bundles.BundleName
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.ScheduledExecutorService
import rego4k.re2.Re2Engine

/**
 * The hosted bundles of a server: the bundle at [defaultPath] as the default bundle, and the bundle at [billingPath] as
 * the bundle `billing`. Each bundle reloads each minute on the [scheduler], and [log] gets each error of a reload.
 */
fun hostedBundles(defaultPath: Path, billingPath: Path, scheduler: ScheduledExecutorService, log: (String) -> Unit): HostedBundles {
    // example docs-server-bundles
    val rego = Rego.standard(Re2Engine, cache = RegoCache(maxBytes = 64L * 1024 * 1024))   // a reload of the same modules is a hit
    val bundles = HostedBundles(
        rego,
        { Bundle.read(defaultPath) },                                           // /v1/data/...
        mapOf(BundleName("billing") to { Bundle.read(billingPath) }),           // /bundles/billing/v1/data/...
    )
    bundles.reload(BundleName("billing"))                                       // read it again now
    bundles.reloadEvery(Duration.ofMinutes(1), scheduler) { name, error -> log("$name: ${error.message}") }
    // example end
    return bundles
}

/** A decision server for [bundles] with OPA's REST API, the dry run of tree shaking and the page of the API docs. */
fun decisionServer(bundles: HostedBundles, authentication: Filter): DecisionServer {
    // example docs-server-modules
    val server = DecisionServer(
        authentication,
        listOf(
            ApiDocs.module(),                    // first: it reads the descriptions of the modules after it
            OpaApi.module(bundles),
            TreeShaking.module(bundles),         // /v1/shaking and the page /shaking
        ),
    )
    // example end
    return server
}
