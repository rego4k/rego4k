package rego4k.stdlib.rego

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.errors.RegoException
import rego4k.values.*
import rego4k.parser.grammar.RegoParser

/** `rego.parse_module` returns the parsed module as OPA AST JSON. This object also has the query-level fallbacks for `rego.metadata.*`. */
internal object Rego {
    val all = listOf(
        Builtin.Pure("rego.parse_module", Type.function("filename" to ScalarType.STRING, "rego" to ScalarType.STRING, result = "output" to Type.objectOf(ScalarType.STRING, Type.ANY))) { args ->
            val m = try {
                RegoParser.parseModuleWithoutAnnotations(args.str(1), args.str(0))
            } catch (e: RegoException) {
                // OPA gives a list of errors, as Go's `ast.Errors` writes it. For an empty module, it gives one error without the prefix.
                throw BuiltinException(if (e.message == "empty module") e.fullMessage else e.report)
            }
            AstJson(m.imports.any { it.enablesNotBodies }).module(m)
        },
        // In rules, the compiler replaces these calls with constants at compile time. Queries have no metadata.
        Builtin.Pure("rego.metadata.chain", Type.function(result = "chain" to Type.arrayOf(Type.ANY))) { Arr.EMPTY },
        Builtin.Pure("rego.metadata.rule", Type.function(result = "output" to Type.ANY)) { Obj.EMPTY },
    )
}
