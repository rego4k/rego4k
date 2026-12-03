package rego4k.caches

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.MessageDigest
import java.util.HexFormat
import rego4k.optins.Rego4kVolatile

/**
 * The canonical form of the modules of a compile. Its SHA-256 hash is a part of the key of a compiled policy in a
 * [RegoCache] (see [PolicyKey]). `Rego` writes the modules. A text has its length first, and a list has its size first.
 * Thus two different inputs never give the same bytes.
 */
@Rego4kVolatile class CanonicalForm {
    private val bytes = ByteArrayOutputStream()
    private val out = DataOutputStream(bytes)

    fun text(text: String) {
        val utf8 = text.encodeToByteArray()
        out.writeInt(utf8.size)
        out.write(utf8)
    }

    fun size(size: Int) = out.writeInt(size)

    /** The SHA-256 hash of the bytes, in hexadecimal. */
    fun sha256(): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()))
}
