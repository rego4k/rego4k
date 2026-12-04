package rego4k.server

import org.http4k.core.Filter
import org.http4k.core.Response
import org.http4k.core.Status.Companion.UNAUTHORIZED
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.caches.RegoCache
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.server.opa.OpaApi
import rego4k.server.bundles.HostedBundles
import rego4k.stdlib.stdlib
import java.nio.file.Path
import java.time.Instant
import java.time.InstantSource
import rego4k.re2.Re2Engine

/** The bundle, the bundles and the authentication filter of the tests of the server. */
object TestServers {
    /** The bundle of the tests: a directory next to this file. */
    val bundle: Path = Path.of("src/test/kotlin/rego4k/server/bundle")

    /** The timestamp of each query of the tests. */
    val timestamp: Instant = Instant.parse("2026-12-01T10:00:00Z")

    /**
     * The authentication filter of a test application: a request must have a bearer token. A request with no token
     * gets 401, and the server does not see it.
     */
    val authentication = Filter { next -> { request -> if (request.header("Authorization") == null) Response(UNAUTHORIZED) else next(request) } }

    /** A `Rego` with OPA's builtins, the [timestamp] and a cache. */
    fun rego() = Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided + Builtins.stdlib.impure, clock = InstantSource.fixed(timestamp), cache = RegoCache())

    /** A bundles with the [bundle] as the default bundle. */
    fun bundles(bundle: () -> Bundle = { Bundle.read(this.bundle) }) = HostedBundles(rego(), bundle)

    /** A server with OPA's REST API for the [bundles], and the [authentication] of the test. */
    fun server(bundles: HostedBundles = bundles()) = DecisionServer(authentication, listOf(OpaApi.module(bundles)))
}
