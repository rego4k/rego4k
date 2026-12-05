@file:JvmName("BundleHashing")

package rego4k.bundles.hashing

import rego4k.bundles.Bundle
import rego4k.bundles.files.Manifest
import rego4k.encodings.JsonWriter
import rego4k.values.Str
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.io.OutputStream

/**
 * The SHA-256 hash of the contents of the bundle: its files and their paths.
 * Two bundles with the same files have the same hash. [revision] tells if the `revision` of the manifest is part of it.
 * Without the revision, the hash also ignores the format of the manifest.
 *
 * The hash is of the uncompressed tar archive that [Bundle.write] compresses, not of the `.tar.gz` file.
 * Different versions of zlib can compress the same archive to different bytes, so the hash of a `.tar.gz` file
 * can change when the JDK changes. The hash of the contents does not change.
 *
 * ```
 * val shaken = bundle.shake(rego, "authz/allow")
 * if (shaken.hash(RevisionHashTreatment.EXCLUDED) != lastDeployed) deploy(shaken)   // deploy only if the behaviour can change
 * ```
 */
fun Bundle.hash(revision: RevisionHashTreatment): BundleHash {
    val bundle = when (revision) {
        RevisionHashTreatment.INCLUDED -> this
        RevisionHashTreatment.EXCLUDED -> copy(manifest = manifest?.withoutRevision())
    }
    val digest = MessageDigest.getInstance("SHA-256")
    DigestOutputStream(OutputStream.nullOutputStream(), digest).use { bundle.writeTar(it) }
    return BundleHash(digest.digest().joinToString("") { "%02x".format(it) })
}

/**
 * The manifest without its `revision`, as compact JSON with the keys in order.
 * Thus the hash does not depend on the whitespace or the key order of the manifest, with or without a revision.
 */
private fun Manifest.withoutRevision(): Manifest = Manifest(JsonWriter.write(value.without(Str("revision"))).toString())
