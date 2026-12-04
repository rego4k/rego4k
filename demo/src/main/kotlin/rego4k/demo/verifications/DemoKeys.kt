package rego4k.demo.verifications

import rego4k.demo.files.DemoFiles
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.signer.SigningKey
import rego4k.signing.verifier.DecisionVerifier
import rego4k.signing.verifier.Key
import rego4k.signing.verifier.Trust
import java.security.cert.CertificateFactory
import java.util.Base64

/**
 * The keys of the signed decisions of the demo, in `keys/`. They are the keys of the tests of
 * `rego4k-signing-verifier`, so they are not secret:
 * - `demo.key`: the private ES256 key that signs each decision.
 * - `demo-chain.pem`: the certificate of the key (`CN=leaf`), then the certificate of the intermediate authority.
 * - `demo-root.pem`: the certificate of the root authority, which the [verifier] trusts.
 */
object DemoKeys {
    /** The key that signs the decisions, with its key ID `rego4k-demo` and its certificate chain. */
    val signingKey = SigningKey(KEY_ID, Key(text("demo.key"), SignatureAlgorithm.ES256), text("demo-chain.pem"))

    /** The trust of a verifier of the decisions of the demo: the root authority of the certificate chain. */
    val trust = Trust.Authorities(text("demo-root.pem"), SignatureAlgorithm.ES256)

    /** Verifies the decisions of the demo with the [trust]. */
    val verifier = DecisionVerifier(trust)

    /**
     * The public key of the signing key, as a PEM `PUBLIC KEY` block. `cosign verify-blob-attestation --key` reads it.
     * It is the key of the first certificate of the chain.
     */
    val publicKey: String = CertificateFactory.getInstance("X.509").generateCertificate(text("demo-chain.pem").byteInputStream()).publicKey.encoded.let { der ->
        "-----BEGIN PUBLIC KEY-----\n" + Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(der) + "\n-----END PUBLIC KEY-----\n"
    }
}

/** The key ID of the signing key of the demo. */
private const val KEY_ID = "rego4k-demo"

/** The text of the key file [name] in `keys/`. */
private fun text(name: String) = DemoFiles.file("keys/$name").readText()
