package rego4k

import rego4k.builtins.StandardBuiltins

/** Evaluates a query without modules and prints each solution. */
fun main(args: Array<String>) {
    val engine = Rego(StandardBuiltins.all)
    try {
        engine.compile(emptyMap()).query(args[0], strictBuiltinErrors = true).forEach { println(it) }
    } catch (e: RegoException) {
        println(e.fullMessage)
    }
}
