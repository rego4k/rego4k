package rego4k.debugger.tools

import rego4k.Rego
import rego4k.debugger.models.ToolOutput
import rego4k.debugger.signals.Signals

/**
 * A tool of the debugger: an action on the files, the query and the input of the page, with an output that the panel
 * of the tools shows below the editors. For example, `Tests` runs the tests of the files, as `opa test` does.
 *
 * The [Debugger][rego4k.debugger.server.Debugger] gets its tools as a list, so an application can leave out a tool,
 * decorate it, or add its own. `OPA_TOOLS` are the tools by default. Each tool has the route `api/tools/<name>`. A tool runs while the page edits: if the
 * page is in a replay, the replay ends.
 *
 * ```
 * Debugger(rego, tools = listOf(Tests()))   // only the tests
 * ```
 */
interface DebuggerTool {
    /** The name of the tool in the path of its action and in the id of its button, for example `test`. */
    val name: String

    /** The text of the button of the tool, for example `Test`. */
    val label: String

    /** What the tool does, as the title of its button. */
    val title: String

    /**
     * Runs the tool with the [rego] of the debugger on the [signals] of the page, after the page saved its editors. It
     * gives the signals after the tool, and its output. Most tools do not change the signals.
     */
    fun run(rego: Rego, signals: Signals): ToolRun

}

/** The [signals] of the page after a tool, and the [output] of the tool. */
class ToolRun(val signals: Signals, val output: ToolOutput)
