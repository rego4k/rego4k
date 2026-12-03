package rego4k.engines

import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.caches.RegoCache
import rego4k.stdlib.stdlib

/**
 * A new engine with the pure builtins of OPA's standard library: `Rego(Builtins.stdlib, cache = cache)`. Each call
 * gives a new engine, so two engines share nothing unless you give them the same [cache]. For other builtins or other
 * parts, use `Rego(...)` with named arguments, for example `Rego(Builtins.stdlib + Builtins.provided, clock = clock)`.
 *
 * ```
 * val policy = Rego.standard().compile(Path.of("policies"))
 * ```
 */
fun Rego.Companion.standard(cache: RegoCache = RegoCache.NONE): Rego = Rego(Builtins.stdlib, cache = cache)
