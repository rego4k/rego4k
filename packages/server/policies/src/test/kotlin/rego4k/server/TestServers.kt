package rego4k.server

import org.http4k.core.Filter
import org.http4k.core.Response
import org.http4k.core.Status.Companion.UNAUTHORIZED
import org.http4k.core.with
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.decisions.Key
import rego4k.decisions.Principal
import rego4k.decisions.signing.SigningKey
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.stdlib.stdlib
import java.io.File
import java.nio.file.Path
import java.time.Instant
import java.time.InstantSource

/** The bundle, the keys and the authentication filter of the tests of the server. */
object TestServers {
    /** The bundle of the tests: a directory next to this file. */
    val bundle: Path = Path.of("src/test/kotlin/rego4k/server/bundle")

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
            if (user == null) Response(UNAUTHORIZED) else next(request.with(DecisionServer.principal of Principal(ISSUER, user)))
        }
    }

    /**
     * The text of a certificate or a key that `make-certificates.sh` of `rego4k-decisions-verification` made with
     * openssl. `root.pem` issued `intermediate.pem`, and `intermediate.pem` issued the leaf certificates.
     */
    fun certificate(name: String): String = File("../../decisions/verification/src/test/kotlin/rego4k/decisions/certificates/$name").readText()

    /** The signing key of the leaf certificate [leaf], with its chain. */
    fun signingKey(leaf: String = "leaf") =
        SigningKey("decisions", Key(certificate("$leaf.key"), SignatureAlgorithm.ES256), certificate("$leaf.pem") + certificate("intermediate.pem"))

    /** A server of the [bundle] with OPA's builtins and the [authentication] of the test. */
    fun server(
        bundle: () -> Bundle = { Bundle.read(this.bundle) },
        signingKey: SigningKey = signingKey(),
        authentication: Filter = this.authentication,
        signImpure: Boolean = false,
    ) = DecisionServer(bundle, Rego(Builtins.stdlib + Builtins.provided + Builtins.impure, timestamps = InstantSource.fixed(timestamp)), signingKey, authentication, signImpure)
}
