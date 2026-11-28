package rego4k

/** Evaluates a query (no modules) and prints each solution. */
fun main(args: Array<String>) {
    val engine = RegoEngine()
    try {
        engine.compile(emptyMap()).query(args[0], null, strict = true).forEach { println(it) }
    } catch (e: RegoException) {
        println(e.fullMessage)
    }
}
