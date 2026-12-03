package rego4k.capabilities

import rego4k.bundles.Bundle

/** The bundles of the cases. */
object TestBundles {
    /** A bundle with the files at their paths. */
    fun bundle(vararg files: Pair<String, String>): Bundle = Bundle.of(files.map { (path, text) -> path to text.toByteArray() })

    /** A policy that allows `alice`, with a list of users in its data. */
    val authz = bundle(
        "authz/policy.rego" to """
            package authz

            allow if input.user == "alice"

            names contains name if some name in data.users

            conflict := 1
            conflict := 2 if input.conflict

            traced if trace("hi")

            division := 1 / 0
        """.trimIndent() + "\n",
        "data.json" to """{"users": ["alice", "bob"]}""",
    )

    /** A module with an unsafe var. */
    val unsafe = bundle("bad/policy.rego" to "package bad\n\nx := y\n")
}
