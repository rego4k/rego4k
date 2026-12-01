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
        Builtin("rego.parse_module", Type.function(ScalarType.STRING, ScalarType.STRING, result = Type.objectOf(ScalarType.STRING, Type.ANY))) { args ->
            val m = try {
                RegoParser.parseModuleWithoutAnnotations(args.str(1), args.str(0))
            } catch (e: RegoException) {
                // OPA gives a list of errors, as Go's `ast.Errors` writes it. For an empty module, it gives one error without the prefix.
                throw BuiltinException(
                    when {
                        e.message == "empty module" -> e.fullMessage
                        e.errors.size == 1 -> "1 error occurred: ${e.fullMessage}"
                        else -> "${e.errors.size} errors occurred:\n" + e.errors.joinToString("\n") { it.fullMessage }
                    },
                )
            }
            AstJson(m.imports.any { it.enablesNotBodies }).module(m)
        },
        // In rules, the compiler replaces these calls with constants at compile time. Queries have no metadata.
        Builtin("rego.metadata.chain", Type.function(result = Type.arrayOf(Type.ANY))) { Arr.EMPTY },
        Builtin("rego.metadata.rule", Type.function(result = Type.ANY)) { Obj.EMPTY },
    )
}
