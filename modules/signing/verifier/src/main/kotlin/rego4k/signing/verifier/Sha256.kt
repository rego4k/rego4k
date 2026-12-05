package rego4k.signing.verifier

import rego4k.signing.encodings.CanonicalJson
import rego4k.values.Value
import java.security.MessageDigest

/** A SHA-256 digest, as 64 lowercase hex digits. */
data class Sha256(val hex: String) {
    override fun toString() = hex

    companion object {
        /**
         * The SHA-256 of the canonical JSON form of [value] (see [CanonicalJson]). Bundle signing hashes a structured file
         * in the same way. Thus a change to the whitespace or the key order of a JSON document does not change the digest.
         */
        @JvmStatic
        fun of(value: Value): Sha256 =
            Sha256(MessageDigest.getInstance("SHA-256").digest(CanonicalJson.write(value).toByteArray()).joinToString("") { "%02x".format(it) })
    }
}
