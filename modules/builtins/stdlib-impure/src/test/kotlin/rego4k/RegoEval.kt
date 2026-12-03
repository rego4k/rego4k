package rego4k

import rego4k.builtins.Builtins
import rego4k.errors.RegoException
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.yaml.yaml

/** Evaluates a query without modules and prints each solution. */
fun main(args: Array<String>) {
    val engine = Rego(Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml)
    try {
        engine.compile(emptyMap()).query(args[0], strictBuiltinErrors = true).forEach { println(it) }
    } catch (e: RegoException) {
        println(e.fullMessage)
    }
}
