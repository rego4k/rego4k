package rego4k.stdlib.cryptography

import rego4k.types.ScalarType
import rego4k.types.Type
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import rego4k.builtins.*
import rego4k.values.*

/** The `crypto.*` builtins: hashes, HMACs and X.509 ([X509]). */
internal object Cryptography {
    private fun hash(alg: String, s: ByteArray) = MessageDigest.getInstance(alg).digest(s).joinToString("") { "%02x".format(it) }

    private fun hmac(alg: String, msg: ByteArray, key: ByteArray): String {
        val mac = Mac.getInstance(alg)
        mac.init(SecretKeySpec(key, alg))
        return mac.doFinal(msg).joinToString("") { "%02x".format(it) }
    }

    private fun safeHmac(alg: String, msg: ByteArray, key: ByteArray): String = try {
        hmac(alg, msg, key)
    } catch (e: IllegalArgumentException) {
        // `SecretKeySpec` rejects an empty key. HMAC with an empty key is equal to HMAC with a zero block.
        val mac = Mac.getInstance(alg)
        mac.init(SecretKeySpec(ByteArray(1), alg))
        val blockKey = object : javax.crypto.SecretKey {
            override fun getAlgorithm() = alg
            override fun getFormat() = "RAW"
            override fun getEncoded() = ByteArray(0)
        }
        mac.init(blockKey)
        mac.doFinal(msg).joinToString("") { "%02x".format(it) }
    }

    val all = listOf(
        Builtin.Pure("crypto.md5", Type.function("x" to ScalarType.STRING, result = "y" to ScalarType.STRING), description = "Returns a string representing the input string hashed with the MD5 function") { args -> Str(hash("MD5", args.bytes(0))) },
        Builtin.Pure("crypto.sha1", Type.function("x" to ScalarType.STRING, result = "y" to ScalarType.STRING), description = "Returns a string representing the input string hashed with the SHA1 function") { args -> Str(hash("SHA-1", args.bytes(0))) },
        Builtin.Pure("crypto.sha256", Type.function("x" to ScalarType.STRING, result = "y" to ScalarType.STRING), description = "Returns a string representing the input string hashed with the SHA256 function") { args -> Str(hash("SHA-256", args.bytes(0))) },
        Builtin.Pure("crypto.hmac.md5", Type.function("x" to ScalarType.STRING, "key" to ScalarType.STRING, result = "y" to ScalarType.STRING), description = "Returns a string representing the MD5 HMAC of the input message using the input key.") { args -> Str(safeHmac("HmacMD5", args.bytes(0), args.bytes(1))) },
        Builtin.Pure("crypto.hmac.sha1", Type.function("x" to ScalarType.STRING, "key" to ScalarType.STRING, result = "y" to ScalarType.STRING), description = "Returns a string representing the SHA1 HMAC of the input message using the input key.") { args -> Str(safeHmac("HmacSHA1", args.bytes(0), args.bytes(1))) },
        Builtin.Pure("crypto.hmac.sha256", Type.function("x" to ScalarType.STRING, "key" to ScalarType.STRING, result = "y" to ScalarType.STRING), description = "Returns a string representing the SHA256 HMAC of the input message using the input key.") { args -> Str(safeHmac("HmacSHA256", args.bytes(0), args.bytes(1))) },
        Builtin.Pure("crypto.hmac.sha512", Type.function("x" to ScalarType.STRING, "key" to ScalarType.STRING, result = "y" to ScalarType.STRING), description = "Returns a string representing the SHA512 HMAC of the input message using the input key.") { args -> Str(safeHmac("HmacSHA512", args.bytes(0), args.bytes(1))) },
        Builtin.Pure("crypto.hmac.equal", Type.function("mac1" to ScalarType.STRING, "mac2" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN), description = "Returns a boolean representing the result of comparing two MACs for equality without leaking timing information.") { args -> Bool(MessageDigest.isEqual(args.bytes(0), args.bytes(1))) },
    ) + X509.all
}
