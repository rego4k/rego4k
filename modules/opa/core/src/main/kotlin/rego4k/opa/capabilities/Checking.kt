package rego4k.opa.capabilities

import rego4k.bundles.Bundle
import rego4k.errors.RegoException

/** The check of a policy, as `opa check -b .` does it: the engine parses and compiles the modules of a bundle. */
interface Checking {
    /** The errors of the parse and the compile of the modules of [bundle], in OPA's order. If the modules compile, the list is empty. */
    fun check(bundle: Bundle): List<RegoException>
}
