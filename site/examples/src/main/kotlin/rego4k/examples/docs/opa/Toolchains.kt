package rego4k.examples.docs.opa

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.engines.standard
import rego4k.examples.policies
import rego4k.opa.capabilities.Evaluation
import rego4k.opa.Toolchain
import rego4k.opa.embedded.embedded
import rego4k.values.Bool
import rego4k.values.Value
import rego4k.re2.Re2Engine

// example docs-opa-toolchain
/** True if the entrypoint `authz/allow` of [bundle] allows [input], with any engine of OPA's capabilities. */
fun allowed(engine: Evaluation, bundle: Bundle, input: Value): Boolean =
    engine.data(bundle, "authz/allow", input).result == Bool.TRUE

// allowed(Opa.cli(), bundle, input)                              the opa binary
// allowed(Toolchain.embedded(Rego.standard(Re2Engine)), bundle, input)    rego4k in the process
// example end

/** True if the policies of the guides allow [input], with rego4k in the process. */
fun allowedByPolicies(input: Value): Boolean = allowed(Toolchain.embedded(Rego.standard(Re2Engine)), Bundle.read(policies), input)
