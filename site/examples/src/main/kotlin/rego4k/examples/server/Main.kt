package rego4k.examples.server

/** Starts the decision server of the guide "Build a custom decision server" on http://localhost:8181, with one token. */
fun main() {
    val server = startDecisionServer(8181, authentication(mapOf("a secret token" to Token("https://login.example.com", "billing"))))
    println("The decision server: http://localhost:${server.port()}/v1/data/authz/allow, with \"Authorization: Bearer a secret token\"")
}
