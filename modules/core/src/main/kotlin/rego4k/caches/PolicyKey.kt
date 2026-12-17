package rego4k.caches

import rego4k.compiler.Compiler
import rego4k.parser.grammar.Parser

/**
 * The key of a compiled policy in a [RegoCache].
 * - [hash]: the SHA-256 hash of the name and the text of each module (see [CanonicalForm]).
 * - [parser]: the parser of the `Rego`. For example, two `RegoParser`s are equal if they call the same implementations
 *   of `yaml.unmarshal` (see `RegoParser.calledBuiltins`).
 * - [compiler]: the compiler of the `Rego`. For example, two `RegoCompiler`s are equal if their builtins have the same
 *   signatures, and if their type checkers are equal.
 *
 * Two keys are equal if their parts are equal. Thus two `Rego`s share a policy only if their parsers are equal and their
 * compilers are equal. A parser or a compiler with no `equals` of its own is equal only to itself. The hash code is the
 * hash code of [hash], because equal keys have equal hashes.
 */
class PolicyKey(
    private val hash: String,
    private val parser: Parser,
    private val compiler: Compiler
) {

    override fun equals(other: Any?) =
        other is PolicyKey &&
                hash == other.hash &&
                parser == other.parser &&
                compiler == other.compiler

    override fun hashCode() = hash.hashCode()
}
