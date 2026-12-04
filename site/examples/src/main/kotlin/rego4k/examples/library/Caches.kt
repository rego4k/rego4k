package rego4k.examples.library

import rego4k.Rego
import rego4k.caches.RegoCache
import rego4k.engines.standard
import rego4k.re2.Re2Engine

/** An engine that keeps the compiled policies of a service that compiles the same modules again, for example on each reload. */
fun cachedRego(): Rego {
    // example library-cache
    val rego = Rego.standard(
        Re2Engine,
        cache = RegoCache(maxBytes = 64L * 1024 * 1024, maxEntries = 100),
    )
    // example end
    return rego
}
