package rego4k.provided.opa

import rego4k.builtins.Builtin
import rego4k.types.ScalarType
import rego4k.types.Type

/**
 * The builtin `opa.runtime`. It gives the runtime value of `Rego`. By default, the value is an empty object, because
 * rego4k has no OPA runtime. It is a provided builtin: the query records the value.
 */
internal object Opa {
    val all = listOf(
        Builtin.Provided("opa.runtime", Type.function(result = "output" to Type.objectOf(ScalarType.STRING, Type.ANY)), description = "Returns an object that describes the runtime environment where OPA is deployed.") { runtime },
    )
}
