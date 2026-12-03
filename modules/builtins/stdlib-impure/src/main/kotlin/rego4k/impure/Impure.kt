package rego4k.impure

import rego4k.builtins.Builtins
import rego4k.impure.http.Http
import rego4k.impure.net.Net
import rego4k.impure.numbers.Numbers
import rego4k.impure.tokens.Tokens
import rego4k.impure.uuid.Uuid

/** The impure builtins of each category, in the order of the OPA policy reference. */
private val impure by lazy {
    Builtins.of(
        Numbers.all +
            Tokens.all +
            Http.all +
            Net.all +
            Uuid.all
    )
}

/**
 * The impure builtins of OPA's standard library (see `Builtin.Impure`): `rand.intn`, `uuid.rfc4122`, `http.send` and
 * `net.lookup_ip_addr`. Add them after `Builtins.stdlib`: `Builtins.stdlib + Builtins.impure`. An application that adds
 * them cannot reproduce the result of a query that calls them.
 *
 * They replace `io.jwt.encode_sign` and `io.jwt.encode_sign_raw`. The builtins of `Builtins.stdlib` sign with
 * `HS*`, `RS*` and `EdDSA`. These builtins also sign with `ES*` and `PS*`, whose signatures use a random value.
 */
val Builtins.Companion.impure
    get() = rego4k.impure.impure
