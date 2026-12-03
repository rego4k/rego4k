package rego4k.caches

import rego4k.parser.grammar.Parser

/**
 * The key of a compiled policy in a [RegoCache].
 * - [hash]: the SHA-256 hash of the inputs of the compile (see [CanonicalForm]).
 * - [parser]: the parser of the `Rego`. Two `Rego`s share a policy only if their parsers are equal. For example, two
 *   `RegoParser`s are equal if they call the same implementations of `yaml.unmarshal` (see `RegoParser.calledBuiltins`).
 *
 * Two keys are equal if their parts are equal. The hash code is the hash code of [hash], because equal keys have
 * equal hashes.
 */
internal class PolicyKey(private val hash: String, private val parser: Parser) {
    override fun equals(other: Any?) = other is PolicyKey && hash == other.hash && parser == other.parser

    override fun hashCode() = hash.hashCode()
}
