package rego4k.debugger.models

/**
 * The parts of the page of the debugger. While the page edits, [editors] has the editors and [code] is null. In a
 * replay, [code] is the source of the focused file, [editors] is null, and the panels show the current step.
 */
class PageModel(
    val toolbar: Toolbar,
    val messages: Messages,
    val explorer: Explorer,
    val editors: Editors?,
    val code: CodeView?,
    val step: StepPanel,
    val bindings: Bindings,
    val input: InputPanel,
    val output: JsonTree,
    val data: JsonTree,
    val result: JsonTree,
    val trace: Trace,
)
