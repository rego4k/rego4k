package rego4k.stdlib.regex

/**
 * A regex engine for the builtins that compile a regex (`Builtins.Pure.stdlib(regex)`). OPA uses Go's `regexp` package
 * (RE2). An engine gives the syntax of the patterns, the matches and the running time. The builtins supply the rest
 * of Go's semantics on top of [CompiledRegex.find]: the empty matches of `FindAll`, `Split` and `ReplaceAll`, and the
 * expansion of `$1` and `${name}`.
 */
interface RegexEngine {
    /** Compiles [pattern]. If the pattern is not valid, it throws a `BuiltinException` that tells why. */
    fun compile(pattern: String): CompiledRegex
}

/** A pattern that a [RegexEngine] compiled. All indices are UTF-16 indices in the input. */
interface CompiledRegex {
    /** The name of each group, by the number of the group. Group 0 is the whole match. A group without a name has the name "". */
    val groupNames: List<String>

    /**
     * Finds the leftmost match that starts at [from] or after it. The text before [from] is context for `^` and `\b`.
     * The result has the start and the end of each group, as Go's `FindStringSubmatchIndex` does:
     * `[start0, end0, start1, end1, ...]`. A group that is not part of the match has -1 and -1.
     * If there is no match, the result is null.
     */
    fun find(input: String, from: Int): IntArray?
}
