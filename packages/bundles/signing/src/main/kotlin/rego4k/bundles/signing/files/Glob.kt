package rego4k.bundles.signing.files


/**
 * A pattern for `exclude_files`. It is a port of Go's `filepath.Match` (`path/filepath/match.go`) on Unix:
 * - `*` matches any sequence of bytes except `/`.
 * - `?` matches one rune except `/`.
 * - `[abc]`, `[a-z]` and `[^a-z]` match one rune of a class. A class can match `/`.
 * - `\` makes the next character literal.
 *
 * If the pattern is bad (`ErrBadPattern` in Go), it matches no path. OPA's `isFileExcluded` ignores the error,
 * so it does not exclude the file.
 *
 * Go works on the UTF-8 bytes of a string. This class does the same: it keeps each UTF-8 byte in one [Char] of a
 * Latin-1 string. Thus `s[0]` and `s.substring(n)` have the meaning of `s[0]` and `s[n:]` in Go.
 *
 * ```
 * Glob("*.wasm").matches("policy.wasm")          // true
 * Glob("*.wasm").matches("lib/policy.wasm")      // false: `*` does not match `/`
 * ```
 */
class Glob(pattern: String) {
    private val pattern = bytes(pattern)

    fun matches(path: String): Boolean =
        try {
            match(pattern, bytes(path))
        } catch (e: BadPattern) {
            false
        }

    /** Go's `ErrBadPattern`. */
    private class BadPattern : Exception("syntax error in pattern")

    private class Chunk(val star: Boolean, val chunk: String, val rest: String)

    private fun match(fullPattern: String, fullName: String): Boolean {
        var pattern = fullPattern
        var name = fullName
        chunks@ while (pattern.isNotEmpty()) {
            val scanned = scanChunk(pattern)
            val chunk = scanned.chunk
            pattern = scanned.rest
            // A trailing `*` matches the rest of the name, unless the rest has a `/`.
            if (scanned.star && chunk.isEmpty()) return SEPARATOR !in name
            // The match at the current position. The last chunk must use all of the name.
            val rest = matchChunk(chunk, name)
            if (rest != null && (rest.isEmpty() || pattern.isNotEmpty())) {
                name = rest
                continue
            }
            if (scanned.star) {
                // The match after i + 1 bytes. The star cannot skip a `/`.
                var i = 0
                while (i < name.length && name[i] != SEPARATOR) {
                    val skipped = matchChunk(chunk, name.substring(i + 1))
                    if (skipped != null && !(pattern.isEmpty() && skipped.isNotEmpty())) {
                        name = skipped
                        continue@chunks
                    }
                    i++
                }
            }
            return false
        }
        return name.isEmpty()
    }

    /** Divides [pattern] into the stars at its start, the chunk until the next star, and the rest. */
    private fun scanChunk(pattern: String): Chunk {
        val unstarred = pattern.trimStart('*')
        var inRange = false
        var i = 0
        scan@ while (i < unstarred.length) {
            when (unstarred[i]) {
                '\\' -> if (i + 1 < unstarred.length) i++
                '[' -> inRange = true
                ']' -> inRange = false
                '*' -> if (!inRange) break@scan
            }
            i++
        }
        return Chunk(unstarred.length < pattern.length, unstarred.substring(0, i), unstarred.substring(i))
    }

    /**
     * Matches [chunk] at the start of [name], and gives the rest of the name, or null if the chunk does not match.
     * After a failure, it continues to read the chunk, to examine its syntax.
     */
    private fun matchChunk(fullChunk: String, name: String): String? {
        var chunk = fullChunk
        var s = name
        var failed = false
        while (chunk.isNotEmpty()) {
            if (!failed && s.isEmpty()) failed = true
            when (chunk[0]) {
                '[' -> {
                    var r = 0
                    if (!failed) {
                        val (rune, n) = decodeRune(s)
                        r = rune
                        s = s.substring(n)
                    }
                    chunk = chunk.substring(1)
                    val negated = chunk.startsWith('^')
                    if (negated) chunk = chunk.substring(1)
                    var match = false
                    var ranges = 0
                    while (true) {
                        if (chunk.startsWith(']') && ranges > 0) {
                            chunk = chunk.substring(1)
                            break
                        }
                        val lo = escaped(chunk)
                        chunk = lo.second
                        var hi = lo
                        if (chunk[0] == '-') {
                            hi = escaped(chunk.substring(1))
                            chunk = hi.second
                        }
                        if (r in lo.first..hi.first) match = true
                        ranges++
                    }
                    if (match == negated) failed = true
                }
                '?' -> {
                    if (!failed) {
                        if (s[0] == SEPARATOR) failed = true
                        s = s.substring(decodeRune(s).second)
                    }
                    chunk = chunk.substring(1)
                }
                else -> {
                    if (chunk[0] == '\\') {
                        chunk = chunk.substring(1)
                        if (chunk.isEmpty()) throw BadPattern()
                    }
                    if (!failed) {
                        if (chunk[0] != s[0]) failed = true
                        s = s.substring(1)
                    }
                    chunk = chunk.substring(1)
                }
            }
        }
        return if (failed) null else s
    }

    /** Go's `getEsc`: the rune at the start of a class range, and the rest of the chunk. */
    private fun escaped(fullChunk: String): Pair<Int, String> {
        var chunk = fullChunk
        if (chunk.isEmpty() || chunk[0] == '-' || chunk[0] == ']') throw BadPattern()
        if (chunk[0] == '\\') {
            chunk = chunk.substring(1)
            if (chunk.isEmpty()) throw BadPattern()
        }
        val (r, n) = decodeRune(chunk)
        if (r == RUNE_ERROR && n == 1) throw BadPattern()
        val rest = chunk.substring(n)
        if (rest.isEmpty()) throw BadPattern()
        return r to rest
    }

    private companion object {
        const val SEPARATOR = '/'

        /** Go's `utf8.RuneError`. */
        const val RUNE_ERROR = 0xFFFD

        fun bytes(s: String) = String(s.toByteArray(Charsets.UTF_8), Charsets.ISO_8859_1)

        /**
         * Go's `utf8.DecodeRuneInString`: the rune at the start of [s], and its number of bytes.
         * The bytes are the UTF-8 encoding of a Kotlin string, so a rune is bad only if a slice cut it.
         * Then the first byte is a continuation byte, and Go reads 1 byte as [RUNE_ERROR].
         */
        fun decodeRune(s: String): Pair<Int, Int> {
            val length = when (s[0].code) {
                in 0x00..0x7F -> 1
                in 0xC0..0xDF -> 2
                in 0xE0..0xEF -> 3
                in 0xF0..0xF7 -> 4
                else -> return RUNE_ERROR to 1
            }
            return String(s.substring(0, length).toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8).codePointAt(0) to length
        }
    }
}
