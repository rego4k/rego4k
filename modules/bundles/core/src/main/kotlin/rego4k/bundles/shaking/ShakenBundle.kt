package rego4k.bundles.shaking

import rego4k.bundles.Bundle

/**
 * The result of [shake]: the shaken [bundle], and the names of the [builtins] that an engine needs for it.
 * Give the engine only these builtins. Then a builtin that the entrypoints cannot call is not in the engine:
 *
 * ```
 * val all = Builtins.stdlib.pure(Re2Engine) + Builtins.yaml
 * val shaken = bundle.shake(Rego(all), "authz/allow")
 * val rego = Rego(all.only(shaken.builtins))
 * val allowed = shaken.bundle.compile(rego).eval("data.authz.allow", input, shaken.bundle.data(rego))
 * ```
 *
 * The [builtins] are enough to compile the [bundle], to read its data, and to evaluate an entrypoint. A query that calls
 * a builtin itself, for example `count(data.authz.deny)`, also needs that builtin. See [shakenBuiltins].
 */
data class ShakenBundle(
    val bundle: Bundle,
    /** The names of the builtins, in alphabetical order. */
    val builtins: Set<String>,
)
