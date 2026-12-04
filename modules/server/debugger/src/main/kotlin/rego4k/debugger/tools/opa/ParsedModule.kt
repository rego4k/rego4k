package rego4k.debugger.tools.opa

import rego4k.Rego
import rego4k.ast.encodings.AstJson
import rego4k.encodings.AstJsonText
import rego4k.debugger.signals.Signals
import rego4k.debugger.tools.DebuggerTool
import rego4k.debugger.models.ToolOutput
import rego4k.debugger.tools.ToolRun
import rego4k.errors.RegoException

/**
 * Shows the AST of the module in the editor as OPA's AST JSON, as `opa parse --format json` writes it (see
 * [AstJsonText]). The parser of the `Rego` of the debugger parses the module.
 */
object ParsedModule : DebuggerTool {
    override val name = "parse"
    override val label = "Parse"
    override val title = "Show the AST of the module, as opa parse --format json does"

    override fun run(rego: Rego, signals: Signals): ToolRun {
        val file = signals.source
        val output = when {
            !signals.editing || !file.isModule -> ToolOutput(label, "Open a Rego module in the editor to see its AST.", failed = true)
            else -> try {
                val module = rego.parser.parseModule(file.text, file.name)
                val ast = AstJson(notNodes = module.imports.any { it.enablesNotBodies }).module(module)
                ToolOutput(label, "The AST of ${file.name}, as opa parse --format json writes it.", failed = false, text = AstJsonText.indented(ast), json = true)
            } catch (e: RegoException) {
                ToolOutput(label, "${file.name} does not parse.", failed = true, text = e.report)
            }
        }
        return ToolRun(signals, output)
    }
}
