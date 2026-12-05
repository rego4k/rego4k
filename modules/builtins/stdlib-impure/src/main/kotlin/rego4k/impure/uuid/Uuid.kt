package rego4k.impure.uuid

import rego4k.builtins.Builtin
import rego4k.builtins.calls.CallFilter
import rego4k.builtins.str
import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.values.Str

/**
 * `uuid.rfc4122`. It is impure, because it gives a random UUID. One query gives the same UUID for the same argument. A
 * record of a call holds the UUID, but not `k`, because a policy can put any text in it.
 */
object Uuid {
    val all = listOf(
        Builtin.Impure("uuid.rfc4122", Type.function("k" to ScalarType.STRING, result = "output" to ScalarType.STRING), record = CallFilter.keepArgs(), description = "Returns a new UUIDv4.") { args ->
            val key = args.str(0)
            memo.getOrPut("uuid.rfc4122" to key) { Str(java.util.UUID.randomUUID().toString()) }
        },
    )
}
