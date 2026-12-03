package rego4k.bundles.signing.files

import rego4k.bundles.errors.BundleException
import java.security.MessageDigest

/** A hash algorithm for the files of a signed bundle. [text] is the name in `.signatures.json`, for example `SHA-256`. */
enum class HashAlgorithm(val text: String, private val jdkName: String) {
    MD5("MD5", "MD5"),
    SHA1("SHA-1", "SHA-1"),
    SHA224("SHA-224", "SHA-224"),
    SHA256("SHA-256", "SHA-256"),
    SHA384("SHA-384", "SHA-384"),
    SHA512("SHA-512", "SHA-512"),
    SHA512_224("SHA-512-224", "SHA-512/224"),
    SHA512_256("SHA-512-256", "SHA-512/256");

    fun digest(): MessageDigest = MessageDigest.getInstance(jdkName)

    companion object {
        fun of(text: String): HashAlgorithm = entries.firstOrNull { it.text == text } ?: throw BundleException("unsupported hashing algorithm: $text")
    }
}
