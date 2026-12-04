package rego4k.impure.tokens

import rego4k.builtins.Builtin
import rego4k.stdlib.tokens.jwtSigningBuiltins

/**
 * `io.jwt.encode_sign_raw` and `io.jwt.encode_sign`, also with the `ES*` and `PS*` signatures. They replace the pure
 * builtins of `Builtins.stdlib.pure(regex)`, which do not sign with `ES*` and `PS*`. They are impure, because these signatures use a
 * random value: two signatures of the same token differ.
 */
object Tokens {
    val all = jwtSigningBuiltins(randomSignatures = true) { name, type, description, fn -> Builtin.Impure(name, type, description = description) { args -> fn(args) } }
}
