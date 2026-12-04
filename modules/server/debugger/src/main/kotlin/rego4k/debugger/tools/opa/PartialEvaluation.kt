package rego4k.debugger.tools.opa

import rego4k.Rego
import rego4k.debugger.signals.Signals
import rego4k.debugger.signals.dataDocument
import rego4k.debugger.tools.DebuggerTool
import rego4k.debugger.models.ToolOutput
import rego4k.debugger.tools.ToolRun
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.errors.RegoException
import rego4k.values.Arr
import rego4k.values.Obj

/**
 * Evaluates the query of the page partially, with the input unknown, as `opa eval --partial --unknowns input` does
 * (see `Rego.Policy.partial`). The output is the residual queries and the support modules as OPA's AST JSON, in the
 * object `partial` of `opa eval --format json`. The data files are known.
 */
object PartialEvaluation : DebuggerTool {
    override val name = "partial"
    override val label = "Partial"
    override val title = "Evaluate the query partially with the input unknown, as opa eval --partial --unknowns input does"

    override fun run(rego: Rego, signals: Signals): ToolRun {
        val output = try {
            val result = policy(rego, signals).partial(signals.query, data = dataDocument(signals.files), unknowns = listOf("input"))
            val queries = result.queriesJson()
            val summary = when (queries.size) {
                0 -> "The query is false for each input: no residual query."
                1 -> "1 residual query: the condition on the input that makes the query true."
                else -> "${queries.size} residual queries: the query is true if one of them is true."
            }
            val json = Obj.of("partial" to Obj.of("queries" to Arr(queries), "support" to Arr(result.supportJson())))
            ToolOutput(label, summary, failed = false, text = JsonWriter.pretty(json, "", "  ", escapeHtml = false), json = true)
        } catch (e: RegoException) {
            ToolOutput(label, "The query cannot be evaluated partially.", failed = true, text = e.report)
        } catch (e: JsonReader.JsonError) {
            ToolOutput(label, "A data file is not JSON.", failed = true, text = e.message.orEmpty())
        }
        return ToolRun(signals, output)
    }
}
