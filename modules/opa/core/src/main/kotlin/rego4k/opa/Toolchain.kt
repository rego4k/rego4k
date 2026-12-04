package rego4k.opa

import rego4k.opa.capabilities.BundleBuilding
import rego4k.opa.capabilities.Checking
import rego4k.opa.capabilities.Evaluation
import rego4k.opa.capabilities.Formatting
import rego4k.opa.capabilities.Parsing
import rego4k.opa.capabilities.PartialEvaluation
import rego4k.opa.capabilities.Testing

/**
 * The capabilities that rego4k shares with OPA: evaluation, checking, formatting, parsing, bundle building, partial
 * evaluation and testing. Write against `Toolchain` to change between OPA and rego4k with no other change:
 * ```
 * val engine: Toolchain = if (useOpa) Opa.cli() else Toolchain.embedded(Rego(Builtins.Pure.stdlib(Re2Engine)))
 * ```
 * `Opa.cli()` is in `rego4k-opa-command-line`, and `Toolchain.embedded` is in `rego4k-opa-embedded`.
 */
interface Toolchain : Evaluation, Checking, Formatting, Parsing, BundleBuilding, PartialEvaluation, Testing {
    /** The companion has no members. Another module adds its implementation to it, for example `Toolchain.embedded(rego)`. */
    companion object
}
