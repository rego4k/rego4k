package rego4k.debugger

import rego4k.debugger.signals.Signals

// The policies and the documents of the tests of the debugger. The first policy is the example of the page.

internal val POLICY = Signals.EXAMPLE.modules.single().text
internal val INPUT = Signals.EXAMPLE.input
internal val DATA = Signals.EXAMPLE.data

/** Two rules that the rule index can tell apart by `input.user.roles[0]`. */
internal val INDEXED = """
    package app

    allow if input.user.roles[0] == "dev"
    allow if input.user.roles[0] == "admin"
""".trimIndent()

/** Values that the policy makes from the input. */
internal val MADE = """
    package app

    merged if {
    	m := object.union(input.user, {"extra": 1})
    	m.roles[0] == "dev"
    }
    replaced if data.app.first == "x" with input as {"user": {"roles": ["x"]}}
    first := input.user.roles[0]
""".trimIndent()

/** Calls of impure builtins: `rand.intn` and `http.send`. A replay must give the same values again. */
internal val IMPURE = """
    package app

    numbers := [rand.intn("a", 1000000), rand.intn("b", 1000000), rand.intn("a", 1000000)]
    response := http.send({"method": "GET", "url": "http://example.com/count"}).body
""".trimIndent()
