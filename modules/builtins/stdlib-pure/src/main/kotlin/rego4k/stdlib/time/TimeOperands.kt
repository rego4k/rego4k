package rego4k.stdlib.time

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import rego4k.builtins.*
import rego4k.stdlib.go.time.MAX_NS
import rego4k.stdlib.go.time.MIN_NS
import rego4k.stdlib.go.zoneinfo.TimeZones
import rego4k.values.*
import rego4k.optins.Rego4kVolatile

/**
 * A timestamp operand (OPA's `tzTime`): `ns`, `[ns, tz]` or `[ns, tz, layout]`, for each time builtin. As in OPA,
 * an error names operand 1, also for the second operand of `time.diff`, and the checks come in OPA's order.
 * The [zones] give the zone of a name.
 */
@Rego4kVolatile fun timeArg(v: Value, zones: TimeZones): Triple<ZonedDateTime, Long, String?> {
    fun wrongType(): Nothing = throw typeError(1, v, "either number (ns) or [number (ns), string (tz)]")
    val nsV: Num
    var zone: ZoneId = ZoneOffset.UTC
    var layout: String? = null
    when (v) {
        is Num -> nsV = v
        is Arr -> {
            if (v.size == 0) wrongType()
            nsV = v[0] as? Num ?: throw typeError(1, v[0], "number")
            if (v.size > 1) zone = zones.load((v[1] as? Str)?.value ?: throw typeError(1, v[1], "string"))
            if (v.size > 2) layout = (v[2] as? Str)?.value ?: throw typeError(1, v[2], "string")
        }
        else -> wrongType()
    }
    // OPA reads the timestamp as an exact int64, so a number with a fraction is "too big" too.
    val ns = nsV.toBigIntegerOrNull()
    if (ns == null || ns < MIN_NS || ns > MAX_NS) throw BuiltinException("timestamp too big")
    val l = ns.toLong()
    val inst = Instant.ofEpochSecond(Math.floorDiv(l, 1_000_000_000L), Math.floorMod(l, 1_000_000_000L))
    return Triple(ZonedDateTime.ofInstant(inst, zone), l, layout)
}
