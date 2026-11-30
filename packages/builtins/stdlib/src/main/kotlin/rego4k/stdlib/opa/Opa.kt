package rego4k.stdlib.opa

import rego4k.builtins.*
import rego4k.values.*

/** The builtin `opa.runtime`. It gives an empty object, because rego4k has no OPA runtime. */
internal object Opa {
    val all = listOf(
        Builtin("opa.runtime", 0) { Obj.EMPTY },
    )
}
