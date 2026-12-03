package rego4k.examples.library

import rego4k.examples.policies

/** Runs the examples of the guide "Use rego4k in an existing application", and prints their results. */
fun main() {
    val authorization = Authorization()
    println(authorization.answer("""{"method": "GET", "user": {"name": "alice", "roles": ["viewer"]}}"""))
    println("bob can delete: ${authorization.bobCanDelete()}")
    println("the data of the bundle: ${BundleAuthorization(policies).data}")
    runCatching { compileOrLog("package broken\n\nallow if input.x ==\n") { println("error: $it") } }
}
