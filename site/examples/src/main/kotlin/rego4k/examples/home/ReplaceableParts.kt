package rego4k.examples.home

import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.caches.RegoCache
import rego4k.parser.grammar.Parser
import rego4k.stdlib.stdlib

/** An engine with a decorator of the default parser: it gives [log] the time of each parse of a module. */
fun timedRego(log: (String) -> Unit): Rego {
    fun <T> logTime(step: String, block: () -> T): T {
        val start = System.nanoTime()
        return block().also { log("$step: ${(System.nanoTime() - start) / 1000} µs") }
    }
    // example replaceable-parts
    val parser = Parser(Builtins.stdlib)
    val rego = Rego(
        builtins = Builtins.stdlib,
        parser = object : Parser by parser {   // a decorator of the default parser
            override fun parseModule(source: String, file: String) =
                logTime("parse") { parser.parseModule(source, file) }
        },
        cache = RegoCache(maxBytes = 64_000_000),
    )
    // example end
    return rego
}
