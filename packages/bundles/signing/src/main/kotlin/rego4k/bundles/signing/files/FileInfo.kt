package rego4k.bundles.signing.files

import rego4k.values.*

/**
 * One file in the `files` claim of a bundle signature: its path, the hex digest of its content, and the hash algorithm.
 * ```
 * {"name": "authz/policy.rego", "hash": "6c1f...", "algorithm": "SHA-256"}
 * ```
 */
data class FileInfo(val name: String, val hash: String, val algorithm: String) {
    fun toValue(): Obj = Obj.of("name" to Str(name), "hash" to Str(hash), "algorithm" to Str(algorithm))

    companion object {
        fun of(value: Value): FileInfo {
            val o = value as? Obj
            return FileInfo(text(o?.get("name")), text(o?.get("hash")), text(o?.get("algorithm")))
        }

        private fun text(v: Value?) = (v as? Str)?.value ?: ""
    }
}
