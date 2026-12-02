package rego4k.builtins.contexts

import rego4k.values.Value
import java.time.Instant
import java.time.ZoneId

/**
 * The provided values that one query read (see [ProvidedBuiltinContext]). A value is null if the query did not read it.
 * - [time]: the time of the query.
 * - [zoneData]: the version of the time zone data ([ZoneData.version]).
 * - [localZone]: the local zone of the runtime.
 * - [runtime]: the value of `opa.runtime`.
 *
 * To reproduce the result, give the same time, local zone and runtime again (`Prepared.result`). The time zone data
 * cannot be given again: the JVM that reproduces the result must have the same version.
 */
data class ProvidedValues(
    val time: Instant? = null,
    val zoneData: String? = null,
    val localZone: ZoneId? = null,
    val runtime: Value? = null,
)
