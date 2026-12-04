package rego4k.examples.docs.builtins

import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtin
import rego4k.builtins.Builtins
import rego4k.builtins.str
import rego4k.bundles.Bundle
import rego4k.bundles.shaking.shake
import rego4k.compile
import rego4k.examples.policies
import rego4k.stdlib.stdlib
import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.values.Bool
import rego4k.values.Str
import rego4k.values.Value
import java.time.Instant
import java.time.ZoneOffset
import rego4k.re2.Re2Engine

/** The greeting of a policy that calls a pure builtin of its own, for the [input]. */
fun greeting(input: Value): Value? {
    // example docs-builtins-own
    val hello = Builtin.Pure(
        "greetings.hello",
        Type.function(
            "name" to ScalarType.STRING,
            result = "greeting" to ScalarType.STRING,
        ),
    ) { args -> Str("hello ${args.str(0)}") }
    val rego = Rego(Builtins.Pure.stdlib(Re2Engine) + hello)
    val policy = rego.compile(
        RegoFileName("greetings.rego") to
            RegoFile("package greetings\n\nmessage := greetings.hello(input.name)\n"),
    )
    // "hello alice" for {"name": "alice"}
    val message = policy.eval("data.greetings.message", input)
    // example end
    return message
}

/** True if a policy that calls a provided builtin of its own says that the office is open at the time [at]. */
fun officeOpen(at: Instant): Boolean {
    // example docs-builtins-provided
    val open = Builtin.Provided(
        "office.open",
        Type.function(result = "open" to ScalarType.BOOLEAN),
    ) {
        // the time of the query: the engine records it
        Bool(time.atZone(ZoneOffset.UTC).hour in 9..17)
    }
    val policy = Rego(Builtins.Pure.stdlib(Re2Engine) + open).compile(
        RegoFileName("office.rego") to
            RegoFile("package office\n\nallow if office.open()\n"),
    )
    val result = policy.prepare("data.office.allow").result(timestamp = at)
    // example end
    return result.expressions == listOf(listOf(Bool.TRUE))
}

/** The builtins that the entrypoint `authz/allow` of the policies of the guides can call. */
fun onlyTheBuiltinsOfTheBundle(): Pair<Set<String>, Rego> {
    // example docs-builtins-only
    val bundle = Bundle.read(policies)
    val shaken = bundle.shake(Rego(Builtins.Pure.stdlib(Re2Engine)), "authz/allow")
    // only "equal" (==) and "internal.member_2" (in)
    val rego = Rego(Builtins.Pure.stdlib(Re2Engine).only(shaken.builtins))
    // example end
    return shaken.builtins to rego
}
