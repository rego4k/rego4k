package rego4k.stdlib.semver

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*
import rego4k.values.RegoText
import rego4k.optins.Rego4kVolatile

/** The semantic version builtins: `semver.is_valid` and `semver.compare`, with a port of OPA's `internal/semver`. */
object Semver {
    private val metaIdentifier = Regex("^[0-9A-Za-z-]+(\\.[0-9A-Za-z-]+)*$")

    /** A version of OPA's `semver.Version`. The numbers are int64. */
    @Rego4kVolatile class Version(val major: Long, val minor: Long, val patch: Long, val preRelease: String)

    private fun isAllDecimals(s: String) = s.isNotEmpty() && s.all { it in '0'..'9' }

    /** OPA's `parseNumeric`: decimal digits without a sign and without a leading zero, in the range of an int64. */
    private fun parseNumeric(s: String): Long? =
        if (s.isEmpty() || (s.length > 1 && s[0] == '0') || !isAllDecimals(s)) null else s.toLongOrNull()

    /** OPA's `semver.Parse`: an optional `v`, then major.minor.patch, an optional pre-release and optional metadata. */
    @Rego4kVolatile fun parse(text: String): Version? {
        val noV = text.removePrefix("v")
        val metadata = noV.substringAfter('+', "")
        if (noV.contains('+') && !metaIdentifier.matches(metadata)) return null
        val withoutMetadata = noV.substringBefore('+')
        val preRelease = withoutMetadata.substringAfter('-', "")
        if (withoutMetadata.contains('-') &&
            (!metaIdentifier.matches(preRelease) || preRelease.split('.').any { it.length > 1 && it[0] == '0' && isAllDecimals(it) })
        ) return null
        val numbers = withoutMetadata.substringBefore('-').split('.')
        if (numbers.size != 3) return null
        return Version(parseNumeric(numbers[0]) ?: return null, parseNumeric(numbers[1]) ?: return null, parseNumeric(numbers[2]) ?: return null, preRelease)
    }

    /** OPA's `Version.Compare`. A numeric pre-release identifier that is too big for an int is the largest int, as Go's `Atoi` gives it. */
    @Rego4kVolatile fun compare(a: Version, b: Version): Int {
        compareValues(a.major, b.major).let { if (it != 0) return it.coerceIn(-1, 1) }
        compareValues(a.minor, b.minor).let { if (it != 0) return it.coerceIn(-1, 1) }
        compareValues(a.patch, b.patch).let { if (it != 0) return it.coerceIn(-1, 1) }
        if (a.preRelease == b.preRelease) return 0
        if (a.preRelease.isEmpty()) return 1
        if (b.preRelease.isEmpty()) return -1
        val xs = a.preRelease.split('.')
        val ys = b.preRelease.split('.')
        for (i in 0 until minOf(xs.size, ys.size)) {
            val x = xs[i]
            val y = ys[i]
            if (x.isEmpty() != y.isEmpty()) return if (x.isEmpty()) -1 else 1
            val c = when {
                isAllDecimals(x) && isAllDecimals(y) -> compareValues(x.toLongOrNull() ?: Long.MAX_VALUE, y.toLongOrNull() ?: Long.MAX_VALUE)
                isAllDecimals(x) -> -1
                isAllDecimals(y) -> 1
                else -> x.compareTo(y)
            }
            if (c != 0) return c.coerceIn(-1, 1)
        }
        return compareValues(xs.size, ys.size).coerceIn(-1, 1)
    }

    val all = listOf(
        Builtin.Pure("semver.is_valid", Type.function("vsn" to Type.ANY, result = "result" to ScalarType.BOOLEAN), description = "Validates that the input is a valid SemVer string.") { args -> Bool((args[0] as? Str)?.value?.let(::parse) != null) },
        Builtin.Pure("semver.compare", Type.function("a" to ScalarType.STRING, "b" to ScalarType.STRING, result = "result" to ScalarType.NUMBER), description = "Compares valid SemVer formatted version strings.") { args ->
            val a = args.strValue(0)
            val b = args.strValue(1)
            val va = parse(a.value) ?: throw BuiltinException("operand 1: string ${RegoText.format(a)} is not a valid SemVer")
            val vb = parse(b.value) ?: throw BuiltinException("operand 2: string ${RegoText.format(b)} is not a valid SemVer")
            Num(compare(va, vb))
        },
    )
}
