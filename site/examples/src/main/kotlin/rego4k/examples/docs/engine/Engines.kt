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
import rego4k.provided.stdlib
import rego4k.stdlib.stdlib
import java.time.Instant
import java.time.InstantSource
import java.time.ZoneId
import rego4k.re2.Re2Engine

/** The engines of "Rego and its parts": the standard engine, and an engine with other builtins and other values. */
fun engines(): List<Rego> {
    // example docs-engine-make
    // Rego(Builtins.Pure.stdlib(Re2Engine))
    val standard = Rego.standard(Re2Engine)
    val reproducible = Rego(
        // and time.now_ns, time.date, opa.runtime ...
        Builtins.Pure.stdlib(Re2Engine) + Builtins.Provided.stdlib,
        clock = InstantSource.fixed(Instant.parse("2026-01-15T09:00:00Z")),
        localZone = ZoneId.of("Europe/London"),
        // reject each impure builtin
        pure = true,
    )
    // example end
    return listOf(standard, reproducible)
}

/** The policies of the guides, compiled from their directory and from text. */
fun compiledPolicies(source: String): List<Rego.Policy> {
    val rego = Rego.standard(Re2Engine)
    // example docs-engine-compile
    // each .rego file below the directory
    val fromFiles = rego.compile(policies)
    val fromText = rego.compile(RegoFileName("authz.rego") to RegoFile(source))
    // example end
    return listOf(fromFiles, fromText)
}

/** Compiles the policies of the guides two times with an engine that has a cache, and gives the statistics of the cache. */
fun cacheStatistics(): CacheStatistics {
    // example docs-engine-cache
    val cache = RegoCache(maxBytes = 64L * 1024 * 1024, maxEntries = 100)
    val rego = Rego.standard(Re2Engine, cache = cache)
    // a miss: the engine compiles the modules
    val policy = rego.compile(policies)
    // a hit: the same compiled policy
    val again = rego.compile(policies)
    check(policy.compiled === again.compiled)
    // hits, misses, evictions, entries and bytes
    val statistics = cache.statistics
    // example end
    return statistics
}

/** Compiles the policies of the guides with a parser that records the name of each module that it parses. */
fun parsedModules(): List<String> {
    // example docs-engine-decorate
    val parsed = mutableListOf<String>()
    val parser = Parser(Builtins.Pure.stdlib(Re2Engine))
    val rego = Rego(
        Builtins.Pure.stdlib(Re2Engine),
        // a decorator of the default parser
        parser = object : Parser by parser {
            override fun parseModule(source: String, file: String) =
                parser.parseModule(source, file).also { parsed += file }
        },
    )
    rego.compile(policies)
    // example end
    return parsed
}
