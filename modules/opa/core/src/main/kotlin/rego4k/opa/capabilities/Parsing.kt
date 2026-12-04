package rego4k.opa.capabilities

import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.values.Value

/** The parse of a module, as `opa parse --format json` does it. */
interface Parsing {
    /**
     * OPA's AST JSON of [module], with its comments. [name] is the name of the file in the errors and in the locations.
     * If [locations] is true, each node has its location, as `opa parse --json-include locations` writes it.
     * If the module does not parse, the function throws an [rego4k.opa.OpaException] with the errors.
     */
    fun parse(name: RegoFileName, module: RegoFile, locations: Boolean = false): Value
}
