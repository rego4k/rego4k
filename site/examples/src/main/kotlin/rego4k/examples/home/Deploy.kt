package rego4k.examples.home

import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.bundles.shaking.ShakenBundle
import rego4k.bundles.shaking.shake
import rego4k.stdlib.stdlib
import java.nio.file.Path
import rego4k.re2.Re2Engine

/**
 * The bundle of the home page: the shared rules `lib/roles.rego`, the policy `authz/policy.rego` with the rules `allow`
 * and `audit`, which call one shared rule each, and the roles in `roles/data.json`. Gradle runs the programs and the
 * tests of this module in the directory of the module.
 */
val homeBundle: Path = Path.of("src/main/kotlin/rego4k/examples/home/bundle")

/** The files of [homeBundle] as the page shows them after the shake for `authz/allow`. A test compares them with the shake. */
val shakenHomeBundle: Path = Path.of("src/main/kotlin/rego4k/examples/home/shaken")

/** The bundle of the home page with only the rules and the data that the entrypoint `authz/allow` can reach. */
fun deploy(): ShakenBundle {
    val rego = Rego(Builtins.Pure.stdlib(Re2Engine))
    val bundle = Bundle.read(homeBundle)
    // example shake
    val shaken = bundle.shake(rego, "authz/allow")
    // example end
    return shaken
}
