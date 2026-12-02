package rego4k.impure

import rego4k.builtins.Builtins
import rego4k.impure.http.Http
import rego4k.impure.net.Net
import rego4k.impure.numbers.Numbers
import rego4k.impure.opa.Opa
import rego4k.impure.time.Time
import rego4k.impure.uuid.Uuid
import rego4k.stdlib.impure as stdlibImpure

/** The impure builtins of each category, in the order of the OPA policy reference. */
private val impure by lazy {
    Builtins.stdlibImpure + Builtins.of(
        Numbers.all +
            Time.all +
            Http.all +
            Net.all +
            Uuid.all +
            Opa.all
    )
}

/**
 * The impure builtins of OPA's standard library (see `Builtin.Impure`): `rand.intn`, `uuid.rfc4122`, `http.send`,
 * `net.lookup_ip_addr` and `opa.runtime`. Add them after `Builtins.stdlib`: `Builtins.stdlib + Builtins.impure`.
 * An application that adds them cannot reproduce the result of a query that calls them.
 *
 * They also replace the builtins of `Builtins.stdlib` that read a zone: `time.parse_ns`, `time.date`, `time.clock`,
 * `time.weekday`, `time.format`, `time.add_date` and `time.diff`. The builtins of `Builtins.stdlib` know only UTC and
 * the fixed offsets of a timestamp text. These builtins also know the named zones, `Local` and the zone abbreviations.
 *
 * They also replace `io.jwt.encode_sign` and `io.jwt.encode_sign_raw`. The builtins of `Builtins.stdlib` sign with
 * `HS*`, `RS*` and `EdDSA`. These builtins also sign with `ES*` and `PS*`, whose signatures use a random value.
 */
val Builtins.Companion.impure
    get() = rego4k.impure.impure
