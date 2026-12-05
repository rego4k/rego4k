@file:JvmName("StandardRego")

package rego4k.engines

import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.caches.RegoCache
import rego4k.stdlib.regex.RegexEngine
import rego4k.stdlib.stdlib

/**
 * A new engine with the pure builtins of OPA's standard library: `Rego(Builtins.Pure.stdlib(regex), cache = cache)`.
 * Each call gives a new engine, so two engines share nothing unless you give them the same [cache]. For other builtins
 * or other parts, use `Rego(...)` with named arguments, for example
 * `Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.Provided.stdlib, clock = clock)`.
 *
 * The builtins that compile a regex use [regex]. `JavaRegexEngine` differs from OPA in syntax, in semantics and in
 * running time (see the README of `modules/builtins/re2`). `Re2Engine`, in the module `rego4k-builtins-re2`, gives
 * OPA's regex behaviour.
 *
 * ```
 * val policy = Rego.standard(Re2Engine).compile(Path.of("policies"))
 * ```
 */
@JvmOverloads
fun Rego.Companion.standard(regex: RegexEngine, cache: RegoCache = RegoCache.NONE): Rego =
    Rego(Builtins.Pure.stdlib(regex), cache = cache)

/** A new engine with the pure builtins of OPA's standard library, for callers that do not use Kotlin companion extensions. */
@JvmOverloads
fun create(regex: RegexEngine, cache: RegoCache = RegoCache.NONE): Rego =
    Rego.standard(regex, cache)
