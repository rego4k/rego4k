package rego4k.stdlib.go.zoneinfo

import rego4k.builtins.BuiltinException
import rego4k.stdlib.go.GoStrconv
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import rego4k.optins.Rego4kVolatile

/**
 * UTC, and the fixed offsets that the text of a timestamp gives, for example `+02:00`. These zones need no time zone
 * data. A named zone and a zone abbreviation fail with a message that tells the user to add `Builtins.stdlib.provided`.
 */
@Rego4kVolatile object FixedTimeZones : TimeZones {
    override fun load(name: String): ZoneId =
        if (name == "" || name == "UTC") ZoneOffset.UTC else throw needsData("time zone", name)

    override fun abbreviationOffset(abbreviation: String, second: Long): Int = throw needsData("zone abbreviation", abbreviation)

    /** A fixed offset has no abbreviation. */
    override fun abbreviation(time: ZonedDateTime): String? = null

    /** The error for the zone [name], for example `time zone "Europe/Paris"`. */
    private fun needsData(what: String, name: String) = BuiltinException("$what ${GoStrconv.quote(name)} needs the time zone data: add Builtins.stdlib.provided")
}
