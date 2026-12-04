package rego4k.examples.why

import rego4k.Rego
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.bundles.shaking.shake
import rego4k.examples.home.homeBundle
import rego4k.stdlib.stdlib
import java.nio.file.Path
import kotlin.io.path.readBytes
import rego4k.re2.Re2Engine

/** The shared rules of the page "Why rego4k". Gradle runs the programs and the tests in the directory of the module. */
val sharedRoles: Path = Path.of("src/main/kotlin/rego4k/examples/why/lib/roles.rego")

/**
 * The source of `lib/roles.rego` in a shaken bundle: [sharedRoles], with the policy of the home page that calls
 * `roles.is_admin` from the entrypoint `authz/allow`.
 */
fun shakenRoles(): String {
    val bundle = Bundle.of(
        listOf(
            "lib/roles.rego" to sharedRoles.readBytes(),
            "authz/policy.rego" to homeBundle.resolve("authz/policy.rego").readBytes(),
        ),
    )
    return bundle.shake(Rego(Builtins.stdlib.pure(Re2Engine)), "authz/allow").bundle.modules.getValue(RegoFileName("lib/roles.rego")).source
}
