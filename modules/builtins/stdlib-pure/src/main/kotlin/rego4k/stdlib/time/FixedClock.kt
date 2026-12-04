package rego4k.stdlib.time

import rego4k.builtins.BuiltinException
import rego4k.stdlib.go.zoneinfo.FixedTimeZones
import java.time.Instant
import rego4k.optins.Rego4kVolatile

/**
 * The clock of `Builtins.stdlib.pure(regex)`: UTC and the fixed offsets of a timestamp text ([FixedTimeZones]), and no time of the
 * query. A builtin that reads the time of the query fails with a message that tells the user to add `Builtins.stdlib.provided`.
 */
@Rego4kVolatile object FixedClock : Clock {
    override fun now(): Instant = throw BuiltinException("the time of the query is a provided value: add Builtins.stdlib.provided")

    override val zones = FixedTimeZones
}
