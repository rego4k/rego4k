package rego4k.fuzz.engines

import rego4k.fuzz.FuzzCase
import rego4k.fuzz.comparison.Outcome
import java.io.File

/**
 * Native OPA, the oracle. Most cases run in an [OpaServer], because it is fast. A case runs in [OpaEval] if the server
 * cannot give the correct outcome: the case is strict (the server has no strict builtin errors), the case calls `print`
 * (the server removes the calls), or its input is `null` (the server reads it as no input). A case also runs in [OpaEval] if its modules need each other, because the
 * server cannot add them one at a time.
 */
class Opa(opa: File) : Engine, AutoCloseable {
    private val server = OpaServer(opa)
    private val eval = OpaEval(opa)

    override fun eval(case: FuzzCase): Outcome =
        if (needsEval(case)) eval.eval(case) else server.eval(case).let { if (it == OpaServer.NEEDS_EACH_OTHER) eval.eval(case) else it }

    private fun needsEval(case: FuzzCase) = case.strict || case.input == "null" || (case.modules + case.query).any { PRINT.containsMatchIn(it) }

    override fun close() {
        server.close()
        eval.close()
    }

    private companion object {
        val PRINT = Regex("\\bprint\\(")
    }
}
