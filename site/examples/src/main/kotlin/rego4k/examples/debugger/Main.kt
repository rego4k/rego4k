package rego4k.examples.debugger

/** Starts the debugger of the guide "The debugger and the demo" alone, on http://localhost:8182. */
fun main() {
    val server = startDebugger(8182)
    println("The debugger: http://localhost:${server.port()}/")
}
