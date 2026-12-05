package rego4k.signing.signer

import rego4k.builtins.calls.CallFilter

/**
 * The settings of a [Signing] and its [DecisionSigner]s.
 *
 * - [pure]: if true, the signer does not sign a decision whose query called an impure builtin without a complete
 *   record of the calls. It throws a `DecisionException`. A `Rego` with `pure = true` has no impure builtins.
 * - [recordCalls]: if true, the signer records the calls of impure builtins of each query with a `CallRecorder`. It
 *   uses the filter of [callFilters] for the name of a builtin, or the filter of the builtin. The policy then gets
 *   only what the record holds, even when a decision does not include the record. Thus a caller cannot change what
 *   the policy sees with `Inclusion.CALLS`. A decision includes the record if `sign` gets `Inclusion.CALLS`, and if
 *   the recorder recorded each call.
 * - [callFilters]: the `CallFilter` of each impure builtin by name, in place of the filter of the builtin.
 * - [runtimeKeys]: the keys of `opa.runtime` that a query can read. A decision holds the value of `opa.runtime` if
 *   the query read it. An application can put environment variables or secrets in the runtime, so a read of another
 *   key stops the query.
 * - [dangerouslyRecordWholeRuntime]: if true, the query gets the whole runtime. Each reader of a decision then sees
 *   each key of the runtime, for example a password in an environment variable. Turn it on only if the runtime holds
 *   nothing secret.
 */
data class SigningSettings @JvmOverloads constructor(
    val pure: Boolean = false,
    val recordCalls: Boolean = false,
    val callFilters: Map<String, CallFilter> = emptyMap(),
    val runtimeKeys: Set<String> = setOf("version", "commit"),
    val dangerouslyRecordWholeRuntime: Boolean = false,
)
