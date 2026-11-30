package rego4k.bundles.signing

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.bundles.archives.BundleArchive
import rego4k.bundles.signing.config.SigningConfig
import rego4k.bundles.signing.files.FileInfo
import rego4k.bundles.signing.files.HashAlgorithm
import rego4k.bundles.signing.files.fileDigest
import rego4k.bundles.signing.files.hex
import rego4k.bundles.signing.jwt.JwtSigner
import java.io.OutputStream

/**
 * Writes the bundle as a signed `.tar.gz` file, as `opa build --signing-key` does. `.signatures.json` holds one token,
 * and the token lists each file of the bundle with its SHA-256 digest. OPA and [SignedBundle] can verify it.
 *
 * ```
 * bundle.shake(rego, "authz/allow").writeSigned(out, SigningConfig(File("private_key.pem").readText(), "RS256", keyId = "global_key"), rego)
 * ```
 * The data files and the manifest are parsed to compute their digests. A YAML file needs the `yaml.unmarshal`
 * builtin in [rego].
 */
fun Bundle.writeSigned(out: OutputStream, config: SigningConfig, rego: Rego) {
    val files = files().mapValues { it.value.toByteArray() }
    val infos = files.map { (path, content) -> FileInfo(path, fileDigest(path, content, HashAlgorithm.SHA256, rego).hex(), HashAlgorithm.SHA256.text) }
    val signer = config.signer ?: JwtSigner
    val signatures = Signatures(listOf(signer.sign(infos, config)), signer.name)
    BundleArchive.write(files + (SignedBundle.SIGNATURES_FILE to signatures.text().toByteArray()), out)
}
