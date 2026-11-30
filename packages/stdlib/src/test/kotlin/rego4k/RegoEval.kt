package rego4k

import rego4k.builtin.Builtins
import rego4k.error.RegoException
import rego4k.stdlib.stdlib
import rego4k.yaml.YamlBuiltins

/** Evaluates a query without modules and prints each solution. */
fun main(args: Array<String>) {
    val engine = Rego(Builtins.stdlib + YamlBuiltins.all)
    try {
        engine.compile(emptyMap()).query(args[0], strictBuiltinErrors = true).forEach { println(it) }
    } catch (e: RegoException) {
        println(e.fullMessage)
    }
}
