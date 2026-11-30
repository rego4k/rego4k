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
    private fun hash(alg: String, s: String) = MessageDigest.getInstance(alg).digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun hmac(alg: String, msg: String, key: String): String {
        val mac = Mac.getInstance(alg)
        mac.init(SecretKeySpec(key.toByteArray().let { if (it.isEmpty()) ByteArray(1).copyOf(0) else it }, alg).let { it })
        return mac.doFinal(msg.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private fun safeHmac(alg: String, msg: String, key: String): String = try {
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
        mac.doFinal(msg.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    val all = listOf(
        Builtin("crypto.md5", Type.function(ScalarType.STRING, result = ScalarType.STRING)) { args -> Str(hash("MD5", args.str(0))) },
        Builtin("crypto.sha1", Type.function(ScalarType.STRING, result = ScalarType.STRING)) { args -> Str(hash("SHA-1", args.str(0))) },
        Builtin("crypto.sha256", Type.function(ScalarType.STRING, result = ScalarType.STRING)) { args -> Str(hash("SHA-256", args.str(0))) },
        Builtin("crypto.hmac.md5", Type.function(ScalarType.STRING, ScalarType.STRING, result = ScalarType.STRING)) { args -> Str(safeHmac("HmacMD5", args.str(0), args.str(1))) },
        Builtin("crypto.hmac.sha1", Type.function(ScalarType.STRING, ScalarType.STRING, result = ScalarType.STRING)) { args -> Str(safeHmac("HmacSHA1", args.str(0), args.str(1))) },
        Builtin("crypto.hmac.sha256", Type.function(ScalarType.STRING, ScalarType.STRING, result = ScalarType.STRING)) { args -> Str(safeHmac("HmacSHA256", args.str(0), args.str(1))) },
        Builtin("crypto.hmac.sha512", Type.function(ScalarType.STRING, ScalarType.STRING, result = ScalarType.STRING)) { args -> Str(safeHmac("HmacSHA512", args.str(0), args.str(1))) },
        Builtin("crypto.hmac.equal", Type.function(ScalarType.STRING, ScalarType.STRING, result = ScalarType.BOOLEAN)) { args -> Bool(MessageDigest.isEqual(args.str(0).toByteArray(), args.str(1).toByteArray())) },
    ) + X509.all
}
