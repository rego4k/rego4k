package rego4k.full

import rego4k.builtins.Builtins
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.stdlib.Stdlib
import rego4k.stdlib.regex.RegexEngine
import rego4k.yaml.yaml

/**
 * All the builtins of OPA's library that rego4k has: `pure(regex) + provided + impure + Builtins.yaml`. To use them,
 * `import rego4k.full.all`. `http.send` sends each request with `java.net.http`. For `http.send` on an http4k
 * `HttpHandler`, add `Builtins.httpSend(handler)` of the module `rego4k-builtins-http4k-send` after these builtins.
 *
 * The builtins that compile a regex use [regex]. `JavaRegexEngine` differs from OPA in syntax, in semantics and in
 * running time (see the README of `modules/builtins/re2`). `Re2Engine`, in the module `rego4k-builtins-re2`, gives
 * OPA's regex behaviour.
 *
 * ```
 * val rego = Rego(Builtins.stdlib.all(Re2Engine))
 * ```
 */
fun Stdlib.all(regex: RegexEngine): Builtins = pure(regex) + provided + impure + Builtins.yaml
