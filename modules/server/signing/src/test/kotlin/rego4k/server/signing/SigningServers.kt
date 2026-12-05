package rego4k.server.signing

import org.http4k.core.Filter
import org.http4k.core.Response
import org.http4k.core.Status.Companion.UNAUTHORIZED
import org.http4k.core.with
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.caches.RegoCache
import rego4k.signing.verifier.Key
import rego4k.signing.verifier.Principal
import rego4k.signing.verifier.Trust
import rego4k.signing.verifier.bundles.BundleName
import rego4k.signing.signer.SigningKey
import rego4k.impure.stdlib
import rego4k.provided.stdlib
import rego4k.server.DecisionServer
import rego4k.server.opa.OpaApi
import rego4k.server.bundles.HostedBundles
import rego4k.server.signing.inputs.SignedInputs
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.stdlib.stdlib
import java.io.File
import java.nio.file.Path
import java.time.Instant
import java.time.InstantSource
import rego4k.re2.Re2Engine

/** The bundle, the keys and the authentication filter of the tests of the signed decisions. */
object SigningServers {
    /** The bundle of the tests of `rego4k-server-policies`. */
    val bundle: Path = Path.of("../policies/src/test/kotlin/rego4k/server/bundle")

    /** The timestamp of each query of the tests. */
    val timestamp: Instant = Instant.parse("2026-12-01T10:00:00Z")

    /** The issuer of the principals that [authentication] gives. */
    const val ISSUER = "https://login.example.com"

    /**
     * The authentication filter of a test application. The bearer token is the name of the user. A request with no
     * token gets 401, and the server does not see it.
     */
    val authentication = Filter { next ->
        { request ->
            val user = request.header("Authorization")?.removePrefix("Bearer ")
            if (user == null) Response(UNAUTHORIZED) else next(request.with(SignedDecisions.principal of Principal(ISSUER, user)))
        }
    }

    /**
     * The text of a certificate or a key that `make-certificates.sh` of `rego4k-signing-verifier` made with
     * openssl. `root.pem` issued `intermediate.pem`, and `intermediate.pem` issued the leaf certificates.
     */
    fun certificate(name: String): String = File("../../signing/verifier/src/test/kotlin/rego4k/signing/verifier/certificates/$name").readText()

    /** The signing key of the leaf certificate [leaf], with its chain. */
    fun signingKey(leaf: String = "leaf") =
        SigningKey("decisions", Key(certificate("$leaf.key"), SignatureAlgorithm.ES256), certificate("$leaf.pem") + certificate("intermediate.pem"))

    /** The signing key of an upstream system: the key of `tls-leaf`, with the key ID `billing` and no chain. */
    val upstreamKey = SigningKey("billing", Key(certificate("tls-leaf.key"), SignatureAlgorithm.ES256), null)

    /** The trust of the servers in the upstream of [upstreamKey]. */
    val upstreams = Trust.Keys(mapOf("billing" to Key(certificate("tls-leaf.pem"), SignatureAlgorithm.ES256)))

    /** A bundles with the [bundle] as the default bundle and the [others], with OPA's builtins and the [timestamp]. */
    fun bundles(others: Map<BundleName, () -> Bundle> = emptyMap()) = HostedBundles(
        Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.Provided.stdlib + Builtins.Impure.stdlib, clock = InstantSource.fixed(timestamp), cache = RegoCache()),
        { Bundle.read(bundle) },
        others,
    )

    /** A server with OPA's REST API and the signed decisions of the [bundles], with the values that the [inclusions] allow. */
    fun server(
        bundles: HostedBundles = bundles(),
        signingKey: SigningKey = signingKey(),
        authentication: Filter = this.authentication,
        dangerouslySignImpureDecisions: Boolean = false,
        signedInputs: SignedInputs? = null,
        inclusions: Inclusions = Inclusions(),
    ) = DecisionServer(authentication, listOf(OpaApi.module(bundles), SignedDecisions.module(bundles, signingKey, dangerouslySignImpureDecisions, signedInputs, inclusions)))
}
