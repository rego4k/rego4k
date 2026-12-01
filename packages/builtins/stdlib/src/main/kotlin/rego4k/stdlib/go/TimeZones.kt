package rego4k.stdlib.go

import rego4k.builtins.BuiltinException
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * The zones that the time builtins know. The rules of a named zone, of `Local` and of a zone abbreviation come from the
 * time zone data of the host, and they change when the data changes. UTC and a fixed offset do not change. Thus only
 * the time builtins with [FIXED] are pure.
 */
internal enum class TimeZones {
    /** UTC, and the fixed offsets that the text of a timestamp gives, for example `+02:00`. */
    FIXED {
        override fun load(name: String): ZoneId =
            if (name == "" || name == "UTC") ZoneOffset.UTC else throw needsData("time zone", name)

        override fun abbreviationOffset(abbreviation: String): Int = throw needsData("zone abbreviation", abbreviation)
    },

    /** The zones of the time zone data, `Local` (the zone of the JVM) and the zone abbreviations. */
    DATA {
        /** Go rejects a name with `..` or a name that starts with a slash before it opens a file. The system call to open a file with a NUL byte in its name fails with "invalid argument". */
        override fun load(name: String): ZoneId = when {
            name == "" || name == "UTC" -> ZoneOffset.UTC
            name == "Local" -> ZoneId.systemDefault()
            ".." in name || name.startsWith('/') || name.startsWith('\\') -> throw BuiltinException("time: invalid location name")
            '\u0000' in name -> throw BuiltinException("invalid argument")
            else -> GoTime.fixedZones[name] ?: try { ZoneId.of(name) } catch (e: Exception) { throw BuiltinException("unknown time zone $name") }
        }

        /**
         * rego4k uses UTC as the local zone of Go's `time.Parse`. UTC has no abbreviation other than `UTC`. Thus Go makes
         * a zone with the abbreviation and the offset 0.
         */
        override fun abbreviationOffset(abbreviation: String): Int = 0
    };

    /** Go's `time.LoadLocation`: the zone with the [name]. */
    abstract fun load(name: String): ZoneId

    /**
     * The offset in seconds of a zone [abbreviation] other than `UTC`, for example `EST`, in a parsed time without a
     * numeric offset. Go's `time.Parse` looks for the abbreviation in the local zone of the host.
     */
    abstract fun abbreviationOffset(abbreviation: String): Int
}

/** The error of a pure time builtin for the zone [name], for example `time zone "Europe/Paris"`. */
private fun needsData(what: String, name: String) = BuiltinException("$what ${GoStrconv.quote(name)} needs the time zone data: add Builtins.impure")
