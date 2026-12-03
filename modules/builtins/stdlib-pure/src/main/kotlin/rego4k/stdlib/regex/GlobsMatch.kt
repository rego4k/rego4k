package rego4k.stdlib.regex

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.stdlib.go.globintersection.GlobError
import rego4k.stdlib.go.globintersection.nonEmpty
import rego4k.values.*

/**
 * `regex.globs_match`: true if two "glob regexes" can match a common string. A glob regex has characters, `.` and
 * `[...]` sets. A `*` or a `+` can follow each of these. As OPA does, it uses glob-intersection (`go/globintersection`).
 */
internal object GlobsMatch {
    val all = listOf(
        Builtin.Pure("regex.globs_match", Type.function("glob1" to ScalarType.STRING, "glob2" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN),
            description = "Checks if the intersection of two glob-style regular expressions matches a non-empty set of non-empty strings.\n" +
                "The set of regex symbols is limited for this builtin: only `.`, `*`, `+`, `[`, `-`, `]` and `\\` are treated as special symbols.",
        ) { args ->
            val lhs = args.str(0)
            val rhs = args.str(1)
            Bool(try { nonEmpty(lhs, rhs) } catch (e: GlobError) { throw BuiltinException(e.message!!) })
        },
    )
}
