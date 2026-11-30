package rego4k.bundles.signing.config

import rego4k.bundles.signing.files.FileInfo

/**
 * A verifier plugin, as OPA's `bundle.Verifier`. It verifies the tokens of `.signatures.json`,
 * and returns the files that the signature covers, by path. The caller then compares each file with its digest.
 */
fun interface BundleVerifier {
    fun verify(signatures: List<String>, config: VerificationConfig): Map<String, FileInfo>
}

/**
 * A signer plugin, as OPA's `bundle.Signer`. It makes a signed token for the [files] of a bundle.
 * [name] goes in the `plugin` field of `.signatures.json`, so that a verifier can find the plugin with the same name.
 */
interface BundleSigner {
    val name: String

    fun sign(files: List<FileInfo>, config: SigningConfig): String
}
