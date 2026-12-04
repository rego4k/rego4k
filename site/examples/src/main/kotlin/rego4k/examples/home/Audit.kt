package rego4k.examples.home

import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.re2.Re2Engine

/** An engine whose queries depend only on the policy, the input, the data and the provided values that they read. */
fun auditedRego(): Rego {
    val rego =
        // example home-pure
        // rejects each impure builtin when the builtins are registered
        Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided, pure = true)
        // example end
    return rego
}
