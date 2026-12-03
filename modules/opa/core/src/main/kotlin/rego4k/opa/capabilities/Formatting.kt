package rego4k.opa.capabilities

import rego4k.RegoFile
import rego4k.RegoFileName

/** The format of a module, as `opa fmt` does it. */
interface Formatting {
    /**
     * The text of [module] in the format of `opa fmt`. [name] is the name of the file in the errors. If the module does
     * not parse, the function throws an [rego4k.opa.OpaException].
     */
    fun format(name: RegoFileName, module: RegoFile): String
}
