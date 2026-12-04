package rego4k.examples.docs.bundles

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.bundles.hashing.BundleHash
import rego4k.bundles.hashing.RevisionHashTreatment
import rego4k.bundles.hashing.hash
import rego4k.bundles.shaking.dryruns.DryRun
import rego4k.bundles.shaking.dryruns.shakeDryRun
import rego4k.bundles.shaking.shake
import rego4k.bundles.signing.SignedBundle
import rego4k.bundles.signing.config.KeyConfig
import rego4k.bundles.signing.config.SigningConfig
import rego4k.bundles.signing.config.VerificationConfig
import rego4k.bundles.signing.writeSigned
import rego4k.engines.standard
import rego4k.values.Value
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Path
import kotlin.io.path.outputStream
import kotlin.io.path.readText
import rego4k.re2.Re2Engine

/** True if the bundle at [bundlePath] allows the [input]. */
fun allowedByBundle(bundlePath: Path, input: Value): Boolean {
    // example docs-bundles-read
    val rego = Rego.standard(Re2Engine)
    val bundle = Bundle.read(bundlePath)                     // a directory or a .tar.gz file
    val policy = bundle.compile(rego)                        // checks the roots of the manifest too
    val data = bundle.data(rego)                             // the data files, as one document
    val allowed = policy.allowed("data.authz.allow", input, data)
    // example end
    return allowed
}

/** Writes the bundle at [bundlePath] to the `.tar.gz` file [archive], and gives the hashes of the two bundles. */
fun writtenBundle(bundlePath: Path, archive: Path): Pair<BundleHash, BundleHash> {
    val bundle = Bundle.read(bundlePath)
    // example docs-bundles-write
    archive.outputStream().use { bundle.write(it) }          // the same bundle gives the same bytes
    val hash = bundle.hash(RevisionHashTreatment.EXCLUDED)   // the hash of the contents, without the revision
    // example end
    return hash to Bundle.read(archive).hash(RevisionHashTreatment.EXCLUDED)
}

/** The bundle at [bundlePath], shaken for the entrypoint `authz/allow`, and the dry run of the same tree shaking. */
fun shakenBundle(bundlePath: Path): Pair<Bundle, DryRun> {
    val rego = Rego.standard(Re2Engine)
    val bundle = Bundle.read(bundlePath)
    // example docs-bundles-shake
    val shaken = bundle.shake(rego, "authz/allow")           // the bundle, and the builtins that it needs
    val dryRun = bundle.shakeDryRun(rego, "authz/allow")     // the lines that tree shaking keeps, deletes and adds
    // example end
    return shaken.bundle to dryRun
}

/** Signs the bundle at [bundlePath] with the PEM key [privateKey], and reads it again with the certificate [publicKey]. */
fun signedBundle(bundlePath: Path, privateKey: Path, publicKey: Path): Bundle {
    val rego = Rego.standard(Re2Engine)
    val bundle = Bundle.read(bundlePath)
    // example docs-bundles-sign
    val out = ByteArrayOutputStream()
    bundle.writeSigned(out, SigningConfig(privateKey.readText(), algorithm = "ES256", keyId = "global_key"), rego)
    val config = VerificationConfig(mapOf("global_key" to KeyConfig(publicKey.readText(), algorithm = "ES256")))
    val verified = SignedBundle.read(ByteArrayInputStream(out.toByteArray()), config, rego)   // or a BundleException
    // example end
    return verified
}
