package rego4k.examples.docs.engine

import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.caches.RegoCache
import rego4k.caches.lru.CacheStatistics
import rego4k.compile
import rego4k.engines.standard
import rego4k.examples.policies
import rego4k.parser.grammar.Parser
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import java.time.Instant
import java.time.InstantSource
import java.time.ZoneId
import rego4k.re2.Re2Engine

/** The engines of "Rego and its parts": the standard engine, and an engine with other builtins and other values. */
fun engines(): List<Rego> {
    // example docs-engine-make
    val standard = Rego.standard(Re2Engine)                                 // Rego(Builtins.stdlib.pure(Re2Engine))
    val reproducible = Rego(
        Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided,         // and time.now_ns, time.date, opa.runtime ...
        clock = InstantSource.fixed(Instant.parse("2026-01-15T09:00:00Z")),
        localZone = ZoneId.of("Europe/London"),
        pure = true,                                                        // reject each impure builtin
    )
    // example end
    return listOf(standard, reproducible)
}

/** The policies of the guides, compiled from their directory and from text. */
fun compiledPolicies(source: String): List<Rego.Policy> {
    val rego = Rego.standard(Re2Engine)
    // example docs-engine-compile
    val fromFiles = rego.compile(policies)                                  // each .rego file below the directory
    val fromText = rego.compile(RegoFileName("authz.rego") to RegoFile(source))
    // example end
    return listOf(fromFiles, fromText)
}

/** Compiles the policies of the guides two times with an engine that has a cache, and gives the statistics of the cache. */
fun cacheStatistics(): CacheStatistics {
    // example docs-engine-cache
    val cache = RegoCache(maxBytes = 64L * 1024 * 1024, maxEntries = 100)
    val rego = Rego.standard(Re2Engine, cache = cache)
    val policy = rego.compile(policies)             // a miss: the engine compiles the modules
    val again = rego.compile(policies)              // a hit: the same compiled policy
    check(policy.compiled === again.compiled)
    val statistics = cache.statistics               // hits, misses, evictions, entries and bytes
    // example end
    return statistics
}

/** Compiles the policies of the guides with a parser that records the name of each module that it parses. */
fun parsedModules(): List<String> {
    // example docs-engine-decorate
    val parsed = mutableListOf<String>()
    val parser = Parser(Builtins.stdlib.pure(Re2Engine))
    val rego = Rego(
        Builtins.stdlib.pure(Re2Engine),
        parser = object : Parser by parser {        // a decorator of the default parser
            override fun parseModule(source: String, file: String) = parser.parseModule(source, file).also { parsed += file }
        },
    )
    rego.compile(policies)
    // example end
    return parsed
}
