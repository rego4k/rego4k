package rego4k.examples.builtins

import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.builtins.contexts.ProvidedValues
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.values.Obj
import rego4k.values.Value
import java.nio.file.Path
import java.time.Instant
import java.time.InstantSource
import java.time.ZoneId
import kotlin.io.path.readText
import rego4k.re2.Re2Engine

/** The policy of the provided values: the rules `late` and `token_valid`. Gradle runs the programs in the directory of the module. */
val providedPolicy: Path = Path.of("src/main/kotlin/rego4k/examples/builtins/authz.rego")

/** The modules of [providedPolicy]. */
fun providedModules(): Map<RegoFileName, RegoFile> = mapOf(RegoFileName("authz.rego") to RegoFile(providedPolicy.readText()))

/** The provided values that `data.authz.late` read with a fixed clock, zone and runtime, and whether it called an impure builtin. */
fun fixedProviders(): Pair<ProvidedValues, Boolean> {
    val modules = providedModules()
    val input = Obj.EMPTY
    // example builtins-providers
    val rego = Rego(
        Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided,
        clock = InstantSource.fixed(Instant.parse("2026-01-15T09:00:00Z")),   // the time of each query
        localZone = ZoneId.of("Europe/London"),                                 // the zone of "Local"
        runtime = Obj.of("env" to Obj.EMPTY),                                   // the value of opa.runtime
    )
    val result = rego.compile(modules).prepare("data.authz.late").result(input)
    val provided = result.provided              // the time 2026-01-15T09:00:00Z, and the version of the zone data, for example 2026e
    val impure = result.calledImpureBuiltin     // false
    // example end
    return provided to impure
}

/**
 * The provided values that `data.authz.token_valid` read for the [input], whether it called an impure builtin, and
 * whether the query gives the same solutions again at the recorded time.
 */
fun reproducedResult(input: Value): Triple<ProvidedValues, Boolean, Boolean> {
    val policy = Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided, clock = InstantSource.fixed(Instant.parse("2026-01-15T09:00:00Z"))).compile(providedModules())
    val data = Obj.EMPTY
    // example reproduced-result
    val result = policy.prepare("data.authz.token_valid").result(input, data)
    val provided = result.provided              // the time 2026-01-15T09:00:00Z
    val impure = result.calledImpureBuiltin     // false
    val again = policy.prepare("data.authz.token_valid").result(input, data, timestamp = Instant.parse("2026-01-15T09:00:00Z"))
    // the same solutions, on any day
    // example end
    return Triple(provided, impure, again.solutions == result.solutions)
}
