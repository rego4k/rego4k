package rego4k.bundles.signing.jwt

import rego4k.bundles.errors.BundleException
import rego4k.bundles.gojson.GoStruct
import rego4k.bundles.signing.config.BundleVerifier
import rego4k.bundles.signing.config.VerificationConfig
import rego4k.bundles.signing.files.FileInfo
import rego4k.signing.jws.Jws
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.algorithms.SignatureEncoding
import rego4k.values.*

/**
 * OPA's default verifier. `.signatures.json` must hold exactly one JWT. The verifier:
 * 1. finds the key ID: [VerificationConfig.keyId], else the `kid` header, else the `keyid` claim;
 * 2. verifies the signature with that key and its algorithm;
 * 3. checks that the `scope` claim is the same as the scope of the config, or else of the key;
 * 4. returns the files of the `files` claim, by path.
 *
 * As OPA does, it reads the payload into a Go struct (see [GoStruct]): a claim name selects a field without case
 * (`Files` is `files`), and a claim of the wrong type, for example a number as `scope`, is an error.
 */
object JwtVerifier : BundleVerifier {
    override fun verify(signatures: List<String>, config: VerificationConfig): Map<String, FileInfo> = bundleErrors {
        if (signatures.isEmpty()) throw BundleException(".signatures.json: missing JWT (expected exactly one)")
        if (signatures.size > 1) throw BundleException(".signatures.json: multiple JWTs not supported (expected exactly one)")
        val jws = Jws.parse(signatures.single())
        val payload = GoStruct.read(jws.payload, "bundle.DecodedSignature") {
            int("iat", "int64")
            string("iss")
            Payload(structs("files", "bundle.FileInfo").orEmpty().map { FileInfo.of(it) }, string("scope").orEmpty(), string("keyid").orEmpty())
        }
        val keyId = config.keyId.ifEmpty { (jws.header["kid"] as? Str)?.value.orEmpty() }.ifEmpty { payload.keyId }
        if (keyId.isEmpty()) throw BundleException("verification key ID is empty")
        val key = config.publicKeys[keyId] ?: throw BundleException("verification key corresponding to ID $keyId not found")
        if (!SignatureAlgorithm.of(key.algorithm).verify(key.key, jws.signingInput, jws.signature, SignatureEncoding.JWS)) {
            throw BundleException("failed to verify JWT signature")
        }
        if (payload.scope != config.scope.ifEmpty { key.scope }) throw BundleException("scope mismatch")
        payload.files.associateBy { it.name }
    }

    /** The claims of the payload that the verifier uses. */
    private class Payload(val files: List<FileInfo>, val scope: String, val keyId: String)
}
