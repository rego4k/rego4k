package rego4k.debugger.tools.opa

import rego4k.Rego
import rego4k.debugger.signals.Signals
import rego4k.debugger.tools.DebuggerTool
import rego4k.debugger.models.ToolOutput
import rego4k.debugger.tools.ToolRun
import rego4k.debugger.signals.dataDocument
import rego4k.encodings.JsonReader
import rego4k.errors.RegoException
import rego4k.evaluator.tracers.TraceEvent
import rego4k.evaluator.tracers.Tracer
import rego4k.evaluator.tracers.explanations.Explanation

/**
 * Shows the explanation of the query of the page, as `opa eval --explain full --format pretty` writes it (see
 * [Explanation.FULL]): the location and the event of each step of OPA's trace, without the unifications.
 */
object Explanations : DebuggerTool {
    override val name = "explain"
    override val label = "Explain"
    override val title = "Show the explanation of the query, as opa eval --explain full does"

    override fun run(rego: Rego, signals: Signals): ToolRun {
        val output = try {
            val trace = ArrayList<TraceEvent>()
            val result = policy(rego, signals).prepare(signals.query)
                .result(document(signals.input), dataDocument(signals.files), tracer = Tracer(trace::add))
            val lines = Explanation.FULL.lines(trace)
            ToolOutput(label, "${result.solutions.size} ${if (result.solutions.size == 1) "solution" else "solutions"}, ${lines.size} lines of the explanation.", failed = false, text = lines.joinToString("\n"))
        } catch (e: RegoException) {
            ToolOutput(label, "The query cannot be evaluated.", failed = true, text = e.report)
        } catch (e: JsonReader.JsonError) {
            ToolOutput(label, "The input or a data file is not JSON.", failed = true, text = e.message.orEmpty())
        }
        return ToolRun(signals, output)
    }
}

