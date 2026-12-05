package rego4k.impure.tokens

import rego4k.builtins.Builtin
import rego4k.builtins.calls.CallFilter
import rego4k.stdlib.tokens.jwtSigningBuiltins

/**
 * `io.jwt.encode_sign_raw` and `io.jwt.encode_sign`, also with the `ES*` and `PS*` signatures. They replace the pure
 * builtins of `Builtins.Pure.stdlib(regex)`, which do not sign with `ES*` and `PS*`. They are impure, because these signatures use a
 * random value: two signatures of the same token differ.
 *
 * By default, no record holds a call: the token works until it expires, so it is as secret as the key. A decision that
 * signs a token then cannot be reproduced. [dangerouslyRecordSignedTokens] records the headers, the payload and the token.
 */
object Tokens {
    val all = jwtSigningBuiltins(randomSignatures = true) { name, type, description, fn -> Builtin.Impure(name, type, description = description) { args -> fn(args) } }

    /**
     * The filters that put each token that a policy signs in the record of its calls, with the headers and the payload,
     * but never the key. Give them to a `CallRecorder`. Each reader of the record, for example of a signed decision or a
     * log, can then use each token until it expires, as the policy can. Use them only if the readers may use the tokens,
     * for example for tokens that expire before a reader can get the record, or in a test.
     */
    val dangerouslyRecordSignedTokens: Map<String, CallFilter> = all.associate { it.name to CallFilter.keepArgs(0, 1) }
}
