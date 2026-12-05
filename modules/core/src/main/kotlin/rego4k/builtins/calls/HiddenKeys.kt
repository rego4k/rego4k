package rego4k.builtins.calls

import rego4k.errors.RegoException
import rego4k.values.Obj
import rego4k.values.Value

/**
 * The object [content] with only its [kept] keys. A read of another key of [content] by name throws [error], because
 * the key is not absent: if it looked absent, `not resp.headers["x-revoked"]` would allow a request. A read of a key
 * that [content] does not have gives no value, as for each object. [failed] gets the error too, because a builtin can catch it.
 */
class HiddenKeys internal constructor(
    private val content: Obj,
    private val kept: Set<Value>,
    private val failed: (RegoException) -> Unit,
) : Obj() {
    private val visible: Obj = Obj(content.entries.filter { it.key in kept }.map { it.key to it.value })

    override val size: Int get() = visible.size
    override val keys: Set<Value> get() = visible.keys
    override val entries: Set<Map.Entry<Value, Value>> get() = visible.entries
    override fun isEmpty(): Boolean = visible.isEmpty()
    override fun contains(key: Value): Boolean = get(key) != null
    override fun with(key: Value, value: Value): Obj = visible.with(key, value)
    override fun without(key: Value): Obj = visible.without(key)

    override fun get(key: Value): Value? {
        if (key in content && key !in kept) {
            val error = RegoException(UNRECORDED, "the record of the call does not hold the key $key, so the policy cannot read it")
            failed(error)
            throw error
        }
        return visible[key]
    }

    companion object {
        /** The error code of a read of a key that the record of a call does not hold. OPA has no such error. */
        const val UNRECORDED = "unrecorded_value_error"
    }
}
