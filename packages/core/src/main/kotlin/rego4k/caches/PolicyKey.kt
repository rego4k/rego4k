package rego4k.caches

import rego4k.builtins.Builtin

/**
 * The key of a compiled policy in a [RegoCache].
 * - [hash]: the SHA-256 hash of the inputs of the compile (see [CanonicalForm]).
 * - [parserBuiltins]: the builtins that the parser calls. A `Builtin` is equal only to itself. Thus two `Rego`s share a
 *   policy only if they have the same implementations of these builtins.
 *
 * Two keys are equal if their parts are equal. The hash code is the hash code of [hash], because equal keys have
 * equal hashes.
 */
internal class PolicyKey(private val hash: String, private val parserBuiltins: Set<Builtin>) {
    override fun equals(other: Any?) = other is PolicyKey && hash == other.hash && parserBuiltins == other.parserBuiltins

    override fun hashCode() = hash.hashCode()
}
