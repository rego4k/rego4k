package rego4k.bundles.signing

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.bundles.archives.BundleArchive
import rego4k.bundles.errors.BundleException
import rego4k.bundles.files.isRootFile
import rego4k.bundles.signing.config.VerificationConfig
import rego4k.bundles.signing.files.FileInfo
import rego4k.bundles.signing.files.Glob
import rego4k.bundles.signing.files.HashAlgorithm
import rego4k.bundles.signing.files.fileDigest
import rego4k.bundles.signing.files.hex
import rego4k.bundles.signing.jwt.JwtSigner
import rego4k.bundles.signing.jwt.JwtVerifier
import java.io.InputStream
import java.nio.file.Path

/**
 * Reads signed bundles, as OPA does with a `signing` configuration. It verifies the signature in `.signatures.json`,
 * then it checks the digest of each file of the bundle:
 * - Each file must be in the signature, with the same digest, unless [VerificationConfig.excludeFiles] excludes it.
 *   This includes the files that a [Bundle] ignores, for example `README.md`. As in OPA, the name of a file in the
 *   signature is its path in the archive without a `/` at the start (see `BundleArchive`).
 * - Each file in the signature must be in the bundle.
 * - A path can have only one file. If a tar archive has a second entry with the path of a signed file, the signature
 *   does not include the second entry, as in OPA.
 *
 * As in OPA, a `.signatures.json` with no signatures and no plugin, for example `{}` or `null`, is the same as no file.
 *
 * ```
 * val config = VerificationConfig(mapOf("global_key" to KeyConfig(File("public_key.pem").readText(), "RS256")))
 * val bundle = SignedBundle.read(File("bundle.tar.gz").inputStream(), config, rego)
 * ```
 *
 * The data files and the manifest are parsed to compute their digests. A YAML file needs the `yaml.unmarshal`
 * builtin in the engine.
 */
object SignedBundle {
    const val SIGNATURES_FILE = ".signatures.json"

    /** Reads and verifies a signed `.tar.gz` file. */
    fun read(input: InputStream, config: VerificationConfig, rego: Rego): Bundle = verify(BundleArchive.read(input), config, rego)

    /** Reads and verifies a signed bundle directory. */
    fun read(dir: Path, config: VerificationConfig, rego: Rego): Bundle = verify(BundleArchive.read(dir), config, rego)

    /** Verifies the [files] of a bundle, with their paths, and returns the bundle. */
    fun verify(files: List<Pair<String, ByteArray>>, config: VerificationConfig, rego: Rego): Bundle {
        val (signatureFiles, contents) = files.partition { (path, _) -> isRootFile(path, SIGNATURES_FILE) }
        if (signatureFiles.size > 1) throw BundleException("bundle contains multiple signatures files: ${signatureFiles.joinToString(" and ") { "\"${it.first}\"" }}")
        val bundle = Bundle.of(contents)
        val signatures = signatureFiles.singleOrNull()?.let { Signatures.parse(String(it.second)) }
        if (signatures == null) {
            if (config.signatureRequired) throw BundleException("bundle missing $SIGNATURES_FILE file")
        } else {
            val verifier = if (signatures.plugin in setOf("", JwtSigner.name)) JwtVerifier else config.verifiers[signatures.plugin]
                ?: throw BundleException("no verifier exists under id ${signatures.plugin}")
            checkFiles(contents, verifier.verify(signatures.tokens, config).toMutableMap(), config, rego)
        }
        return bundle
    }

    private fun checkFiles(files: List<Pair<String, ByteArray>>, signed: MutableMap<String, FileInfo>, config: VerificationConfig, rego: Rego) {
        val excluded = config.excludeFiles.map { Glob(it) }
        for ((archivePath, content) in files) {
            val path = archivePath.removePrefix("/")
            if (excluded.any { it.matches(path) }) {
                signed.remove(path)
                continue
            }
            val file = signed.remove(path) ?: throw BundleException("file $path not included in bundle signature")
            if (file.algorithm.isEmpty()) throw BundleException("no hashing algorithm provided for file $path")
            val digest = fileDigest(path, content, HashAlgorithm.of(file.algorithm), rego).hex()
            if (digest != file.hash.lowercase()) throw BundleException("$path: digest mismatch (want: ${file.hash}, got: $digest)")
        }
        if (signed.isNotEmpty()) throw BundleException("file(s) ${signed.keys.sorted()} specified in bundle signatures but not found in the target bundle")
    }
}
