package rego4k.builtins.calls

import rego4k.values.Obj
import rego4k.values.Value

/**
 * The parts of a call of an impure builtin that a record may hold. It is an allowlist: a part that it does not name
 * stays out of the record. The policy gets the same result as the record, so it cannot depend on a part that the
 * record does not have. Each impure builtin has a default filter, and an application can give another (see
 * [CallRecorder]). A filter that records everything has a name that starts with `dangerously`.
 */
interface CallFilter {
    /**
     * The parts of [args] that a record holds, or null if no record may hold a call with them. A replay compares them
     * with the args of each call. They need not identify a call, because the calls come in the order of the record.
     */
    fun args(args: List<Value>): List<Value>?

    /**
     * The parts of [result] that a record holds and the policy gets. To remove a key of an object, give the object to
     * [hide]. A policy that then reads the key by name stops with an error, because the key is not absent.
     */
    fun result(result: Value, hide: Hiding): Value

    companion object {
        /** No record holds a call. A decision that makes the call cannot be reproduced. */
        val NONE: CallFilter = object : CallFilter {
            override fun args(args: List<Value>): List<Value>? = null
            override fun result(result: Value, hide: Hiding) = result
        }

        /**
         * A record holds the whole result and the args at the [indexes]. Leave out an arg that can hold a secret, for
         * example the `str` of `rand.intn`: the order of the calls identifies a call in a replay.
         */
        fun keepArgs(vararg indexes: Int): CallFilter = object : CallFilter {
            override fun args(args: List<Value>): List<Value> = indexes.toList().mapNotNull { args.getOrNull(it) }
            override fun result(result: Value, hide: Hiding) = result
        }
    }
}

/** Removes keys from an object of a result (see [CallFilter.result]). */
fun interface Hiding {
    /** [obj] with only the [kept] keys. A read of another key of [obj] by name stops the query. */
    fun keep(obj: Obj, kept: Set<Value>): Obj
}
