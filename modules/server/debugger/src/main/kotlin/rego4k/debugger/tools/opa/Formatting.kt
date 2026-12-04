package rego4k.debugger.tools.opa

import rego4k.Rego
import rego4k.debugger.signals.Signals
import rego4k.debugger.tools.DebuggerTool
import rego4k.debugger.models.ToolOutput
import rego4k.debugger.tools.ToolRun
import rego4k.errors.RegoException
import rego4k.formatter.FormatException
import rego4k.formatter.Formatter

/**
 * Formats the module in the editor as `opa fmt` does, with the [format] function (by default [Formatter.format]), and
 * puts the result in the editor. The page keeps the text in its signals, so the user can save it or change it again.
 * It also formats the JSON documents, as the button Format of the input does.
 */
class Formatting(private val format: (source: String, file: String) -> String = Formatter::format) : DebuggerTool {
    override val name = "format"
    override val label = "Format"
    override val title = "Format the module in the editor, as opa fmt does"

    override fun run(rego: Rego, signals: Signals): ToolRun {
        val file = signals.source
        if (!signals.editing || !file.isModule) return ToolRun(signals.formatted(), ToolOutput(label, "Formatted the JSON documents. Open a Rego module in the editor to format it.", failed = false))
        return try {
            val formatted = format(file.text, file.name)
            val summary = if (formatted == file.text) "${file.name} is formatted already." else "Formatted ${file.name}, as opa fmt does."
            ToolRun(signals.copy(editor = formatted).saved().formatted(), ToolOutput(label, summary, failed = false))
        } catch (e: RegoException) {
            ToolRun(signals, ToolOutput(label, "${file.name} does not parse, so it cannot be formatted.", failed = true, text = e.report))
        } catch (e: FormatException) {
            ToolRun(signals, ToolOutput(label, e.message ?: "${file.name} cannot be formatted.", failed = true))
        }
    }
}
