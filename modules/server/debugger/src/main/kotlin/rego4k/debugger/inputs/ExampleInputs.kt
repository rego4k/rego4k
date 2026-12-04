package rego4k.debugger.inputs

import rego4k.parser.grammar.Parser
import rego4k.parser.grammar.MetadataBlocks
import rego4k.ast.Rule
import rego4k.ast.terms.ArrayTerm
import rego4k.ast.terms.ObjectTerm
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.debugger.signals.SourceFile
import rego4k.encodings.JsonWriter
import rego4k.errors.RegoException
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Value

/**
 * The example inputs of the [files], in this order:
 * 1. The inputs of the test rules of the modules: each `with input as` in the body of a rule whose name starts with
 *    `test_`, if its value is a constant JSON value. The example has the name of the rule. The second example of a
 *    rule has the suffix ` (2)`, and so on.
 * 2. The example files (see [SourceFile.isExample]): `examples/<name>.input.json` in any directory, with the name `<name>`.
 *    The file `examples/<name>.md` next to it is its description (see [SourceFile.isExampleDescription]).
 *
 * ```rego
 * test_admin if allow with input as {"user": {"roles": ["admin"]}}     # the example "test_admin"
 * ```
 */
fun exampleInputs(files: List<SourceFile>): List<ExampleInput> =
    files.filter { it.isModule }.flatMap(::testInputs) + files.filter { it.isExample }.map { example ->
        val description = example.name.removeSuffix(SourceFile.EXAMPLE_SUFFIX) + SourceFile.DESCRIPTION_SUFFIX
        ExampleInput(example.exampleName, example.text, files.firstOrNull { it.name == description }?.text)
    }

/** The inputs of the test rules of the module [file]. A module that does not parse has none. */
private fun testInputs(file: SourceFile): List<ExampleInput> {
    val module = try {
        Parser(metadataBlocks = MetadataBlocks.COMMENTS).parseModule(file.text, file.name)
    } catch (_: RegoException) {
        return emptyList()
    }
    return module.rules.filterIsInstance<Rule.Defined>().flatMap { rule ->
        val name = (rule.head.ref.head as? Var)?.name?.takeIf { it.startsWith("test_") && rule.head.ref.path.isEmpty() } ?: return@flatMap emptyList()
        val inputs = rule.body.flatMap { expr -> expr.with.filter { it.target.isInput() }.mapNotNull { constant(it.value) } }
        inputs.mapIndexed { i, input -> ExampleInput(if (i == 0) name else "$name (${i + 1})", JsonWriter.pretty(input, "", "  ")) }
    }
}

/** True if this ref is `input`. */
private fun Ref.isInput() = (head as? Var)?.name == "input" && path.isEmpty()

/** The JSON value of the constant [term], or null if it is not a constant JSON value, for example a ref or a set. */
private fun constant(term: Term): Value? = when (term) {
    is Scalar -> term.value
    is ArrayTerm -> Arr(term.items.map { constant(it) ?: return null })
    is ObjectTerm -> Obj(term.entries.map { (key, value) -> (constant(key) ?: return null) to (constant(value) ?: return null) })
    else -> null
}
