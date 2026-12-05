package rego4k.opa

import rego4k.ast.sources.Location
import rego4k.errors.RegoException
import rego4k.values.Arr
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value

/**
 * OPA or rego4k gave errors of Rego, or the engine could not run. [errors] holds the errors of Rego, in OPA's order.
 * It is empty if the engine could not run.
 */
class OpaException @JvmOverloads constructor(message: String, val errors: List<RegoException> = emptyList(), cause: Throwable? = null) : RuntimeException(message, cause) {
    companion object {
        /**
         * The errors of Rego in OPA's JSON: an array of objects with `code`, `message` and `location`. This is the member
         * `errors` of a response of `opa eval --format json` and of OPA's REST API. An error of a bundle has only a
         * message. Then its code is empty.
         */
        fun regoErrors(errors: Value): List<RegoException> = (errors as Arr).map { error ->
            val members = error as Obj
            RegoException((members["code"] as Str?)?.value.orEmpty(), (members["message"] as Str).value, (members["location"] as? Obj)?.let(::location))
        }

        /** The location in OPA's JSON: an object with `file`, `row` and `col`. */
        fun location(location: Obj) =
            Location((location["file"] as Str).value, (location["row"] as Num).toIntOrNull()!!, (location["col"] as Num).toIntOrNull()!!)
    }
}
