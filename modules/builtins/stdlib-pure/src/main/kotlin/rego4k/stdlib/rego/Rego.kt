package rego4k.stdlib.rego

import rego4k.parser.grammar.Parser
import rego4k.parser.grammar.MetadataBlocks
import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.errors.RegoException
import rego4k.values.*
import rego4k.ast.encodings.AstJson

/** `rego.parse_module` returns the parsed module as OPA AST JSON. This object also has the query-level fallbacks for `rego.metadata.*`. */
object Rego {
    val all = listOf(
        Builtin.Pure("rego.parse_module", Type.function("filename" to ScalarType.STRING, "rego" to ScalarType.STRING, result = "output" to Type.objectOf(ScalarType.STRING, Type.ANY)), description = "Parses the input Rego string and returns an object representation of the AST.") { args ->
            // OPA reads the file name first. Its error for the module text also names operand 1.
            val filename = args.str(0)
            // The escaped text keeps each byte that is not UTF-8, so that the parser reports it, as OPA does.
            val text = (args[1] as? Str)?.escapedText() ?: throw typeError(1, args[1], "string")
            val m = try {
                Parser(metadataBlocks = MetadataBlocks.COMMENTS).parseModule(text, filename)
            } catch (e: RegoException) {
                // OPA gives a list of errors, as Go's `ast.Errors` writes it. For an empty module, it gives one error without the prefix.
                throw BuiltinException(if (e.message == "empty module") e.fullMessage else e.report)
            }
            AstJson(m.imports.any { it.enablesNotBodies }).module(m)
        },
        // In rules, the compiler replaces these calls with constants at compile time. Queries have no metadata.
        Builtin.Pure("rego.metadata.chain", Type.function(result = "chain" to Type.arrayOf(Type.ANY)),
            description = "Returns the chain of metadata for the active rule.\n" +
                "Ordered starting at the active rule, going outward to the most distant node in its package ancestry.\n" +
                "A chain entry is a JSON document with two members: \"path\", an array representing the path of the node; and \"annotations\", a JSON document containing the annotations declared for the node.\n" +
                "The first entry in the chain always points to the active rule, even if it has no declared annotations (in which case the \"annotations\" member is not present).",
        ) { Arr.EMPTY },
        Builtin.Pure("rego.metadata.rule", Type.function(result = "output" to Type.ANY), description = "Returns annotations declared for the active rule and using the _rule_ scope.") { Obj.EMPTY },
    )
}
