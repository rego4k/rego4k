package rego4k.evaluator.tracers.explanations

import rego4k.optins.Rego4kVolatile
import rego4k.ast.sources.Location

/**
 * The short names of the files of a trace, as OPA's `getShortenedFileNames` and `TruncateFilePaths` give them. If the
 * longest location is longer than 64 characters, OPA replaces a part of the directories that all the files have
 * with `...`.
 *
 * ```
 * /home/alice/projects/policies/authz/rules/allow.rego:12      # /home/.../authz/rules/allow.rego:12
 * ```
 */
@Rego4kVolatile object FilePaths {
    /** The alias of each file of the [locations]. */
    fun aliases(locations: List<Location>): Map<String, String> {
        val files = LinkedHashSet<String>()
        var longest = 0
        for (location in locations) {
            longest = if (location.file.isNotEmpty()) {
                files += location.file
                maxOf(longest, location.file.length + 1 + location.row.toString().length)
            } else {
                maxOf(longest, "query".length + location.row.toString().length + 1)
            }
        }
        if (files.isEmpty() || longest <= MAX_IDEAL_WIDTH) return files.associateWith { it }
        return truncated(files.toList(), longest)
    }

    /** The files with the longest common part of their directories replaced by `...`, if that part is long enough. */
    private fun truncated(files: List<String>, longest: Int): Map<String, String> {
        var common = commonSubstring(files.map(::afterFirstDirectory))
        val diff = MAX_IDEAL_WIDTH - (longest - common.length + 3)
        if (diff > 0) common = if (diff > common.length) "" else common.dropLast(diff)
        return files.associateWith { if (common.length > 3) it.replaceFirst(common, "...") else it }
    }

    /** The directory of [path] without its first directory, as OPA's `getPathFromFirstSeparator`. */
    private fun afterFirstDirectory(path: String): String {
        val directory = path.substringBeforeLast('/', ".").removePrefix("/")
        val slash = directory.indexOf('/')
        return if (slash > 0) directory.substring(slash + 1) else directory
    }

    /** The longest text that is a part of each of the [texts]. If two parts have that length, the first in the first text. */
    private fun commonSubstring(texts: List<String>): String {
        val first = texts.minBy { it.length }
        for (length in first.length downTo 1) {
            for (start in 0..first.length - length) {
                val part = first.substring(start, start + length)
                if (texts.all { part in it }) return part
            }
        }
        return ""
    }

    /** The longest location that OPA shows without a change, as OPA's `maxIdealLocationWidth`. */
    private const val MAX_IDEAL_WIDTH = 64
}
