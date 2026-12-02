package rego4k.debugger.models

/**
 * The parts of the page of the debugger. While the page edits, [code] is null and the page shows the editors. In a
 * replay, [code] is the source of the active tab, and the panels show the current step.
 */
class PageModel(
    val toolbar: Toolbar,
    val messages: Messages,
    val tabs: Tabs,
    val code: CodeView?,
    val step: StepPanel,
    val bindings: Bindings,
    val input: InputPanel,
    val output: JsonTree,
    val data: JsonTree,
    val result: JsonTree,
    val trace: Trace,
)
