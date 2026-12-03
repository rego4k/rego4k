package rego4k.bundles.hashing

/** The SHA-256 hash of the contents of a bundle, as 64 lowercase hex digits. See [hash]. */
@JvmInline
value class BundleHash(val hex: String) {
    override fun toString() = hex
}
