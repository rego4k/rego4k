package rego4k.examples.builtins

import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.bundles.shaking.shake
import rego4k.stdlib.stdlib
import rego4k.yaml.yaml

/** The builtins that the entrypoint `authz/allow` of the [bundle] can call, and an engine with only these builtins. */
fun onlyBuiltins(bundle: Bundle): Pair<Set<String>, Rego> {
    // example builtins-only
    val shaken = bundle.shake(Rego(Builtins.stdlib + Builtins.yaml), "authz/allow")
    val rego = Rego((Builtins.stdlib + Builtins.yaml).only(shaken.builtins))
    // example end
    return shaken.builtins to rego
}
