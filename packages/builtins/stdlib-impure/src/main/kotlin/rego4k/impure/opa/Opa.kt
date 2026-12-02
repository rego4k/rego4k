package rego4k.impure.opa

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*

/** The builtin `opa.runtime`. It gives an empty object, because rego4k has no OPA runtime.
 * It is impure, because OPA gives the environment and the configuration of the host. */
internal object Opa {
    val all = listOf(
        Builtin.Impure("opa.runtime", Type.function(result = "output" to Type.objectOf(ScalarType.STRING, Type.ANY)), description = "Returns an object that describes the runtime environment where OPA is deployed.") { Obj.EMPTY },
    )
}
