package rego4k.examples.library

import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.compile
import rego4k.engines.standard
import rego4k.errors.RegoException
import rego4k.re2.Re2Engine

/** The log of the service. */
fun interface Log {
    fun error(message: String)
}

/** Compiles the module `broken.rego` with the text [source]. If it does not parse or compile, logs the error and throws it. */
fun compileOrLog(source: String, log: Log): Rego.Policy {
    // example library-errors
    try {
        return Rego.standard(Re2Engine)
            .compile(RegoFileName("broken.rego") to RegoFile(source))
    } catch (e: RegoException) {
        // rego_parse_error: unexpected eof token
        log.error("${e.code}: ${e.message}")
        throw e
    }
    // example end
}
