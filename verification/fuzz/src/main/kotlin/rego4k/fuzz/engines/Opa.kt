package rego4k.fuzz.engines

import rego4k.fuzz.FuzzCase
import rego4k.fuzz.comparison.Outcome
import java.io.File

/**
 * Native OPA, the oracle. Most cases run in an [OpaServer], because it is fast. A case runs in [OpaEval] if the server
 * cannot give the correct outcome: the case is strict (the server has no strict builtin errors), the case calls `print`
 * (the server removes the calls), or its input is `null` (the server reads it as no input). A case also runs in [OpaEval] if its modules need each other, because the
 * server cannot add them one at a time.
 *
 * A case runs in [OpaEval] too if the server rejects its query with a parse error. The server parses a query also as
 * rules. The `rego` package, `opa eval` and rego4k parse a query only as a body, so they accept
 * `not contains(x, "a")`. rego4k copies them, because they define the language of a query.
 */
class Opa(opa: File) : Engine, AutoCloseable {
    private val server = OpaServer(opa)
    private val eval = OpaEval(opa)

    override fun eval(case: FuzzCase): Outcome =
        if (!servable(case)) eval.eval(case) else server.eval(case).let { if (it == OpaServer.NEEDS_EACH_OTHER || it == OpaServer.QUERY_REJECTED) eval.eval(case) else it }

    override fun close() {
        server.close()
        eval.close()
    }
}

/**
 * True if an [OpaServer] can give the correct outcome of the [case]. The server has no strict builtin errors, it removes
 * the calls of `print`, and it reads the input `null` as no input. Thus such a case needs [OpaEval]. A case with
 * unknowns needs [OpaEval] too: `opa eval --partial` names the support modules as rego4k's command line does.
 */
fun servable(case: FuzzCase) = !case.strict && case.unknowns == null && case.input != "null" && (case.modules + case.query).none { PRINT.containsMatchIn(it) }

private val PRINT = Regex("\\bprint\\(")
