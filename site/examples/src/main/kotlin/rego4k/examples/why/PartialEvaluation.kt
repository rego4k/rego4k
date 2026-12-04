package rego4k.examples.why

import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.compile
import rego4k.stdlib.stdlib
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value
import java.nio.file.Path
import kotlin.io.path.readText
import rego4k.re2.Re2Engine

/** The data-filtering example of OPA's documentation: a user can read a document that they own, or a public document. */
val dataFiltering: Path = Path.of("src/main/kotlin/rego4k/examples/why/example.rego")

/** The residual queries and the support modules of `data.example.allow` for alice, with `input.document` unknown. */
fun residualQueries(): Pair<List<Value>, List<Value>> {
    val policy = Rego(Builtins.stdlib.pure(Re2Engine)).compile(RegoFileName("example.rego") to RegoFile(dataFiltering.readText()))
    // example partial-evaluation
    val result = policy.partial(
        "data.example.allow == true",
        input = Obj.of("user" to Str("alice"), "method" to Str("GET")),
        unknowns = listOf("input.document"),
    )
    val queries = result.queriesJson()
    val support = result.supportJson()
    // example end
    return queries to support
}
