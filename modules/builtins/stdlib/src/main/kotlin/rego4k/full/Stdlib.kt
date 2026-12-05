@file:JvmName("StandardBuiltins")

package rego4k.full

import rego4k.builtins.Builtins
import rego4k.impure.stdlib
import rego4k.provided.stdlib
import rego4k.stdlib.regex.RegexEngine
import rego4k.stdlib.stdlib
import rego4k.yaml.yaml

/**
 * All the builtins of OPA's library that rego4k has: `Builtins.Pure.stdlib(regex)`, `Builtins.Provided.stdlib`,
 * `Builtins.Impure.stdlib` and `Builtins.yaml`. To use them, `import rego4k.full.stdlib`. `http.send` sends each
 * request with `java.net.http`. For `http.send` on an http4k `HttpHandler`, add `Builtins.httpSend(handler)` of the
 * module `rego4k-builtins-http4k-send` after these builtins.
 *
 * You must give a [RegexEngine], so that each application chooses its regex engine explicitly. The builtins that
 * compile a regex use [regex]. `JavaRegexEngine` differs from OPA in syntax, in semantics and in running time (see
 * the README of `modules/builtins/re2`). `Re2Engine`, in the module `rego4k-builtins-re2`, gives OPA's regex behaviour.
 *
 * ```
 * val rego = Rego(Builtins.stdlib(Re2Engine))
 * ```
 */
fun Builtins.Companion.stdlib(regex: RegexEngine): Builtins =
    Builtins.Pure.stdlib(regex) + Builtins.Provided.stdlib + Builtins.Impure.stdlib + Builtins.yaml

/** All builtins of OPA's standard library that rego4k provides, for callers that do not use Kotlin companion extensions. */
fun stdlib(regex: RegexEngine): Builtins = Builtins.stdlib(regex)
