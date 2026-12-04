package rego4k.debugger.models

/**
 * The parts of the page of the debugger. The [catalog] is null if the debugger has no catalog of bundles. While the
 * page edits, [editors] has the editors and [code] is null. In a replay, [code] is the source of the focused file,
 * [editors] is null, and the panels show the current step. The [toggles] are the toggles of the layout.
 *
 * [open] is the state of each [Toggle] of the page, by its name: the value of the signal `open` of the response.
 */
class PageModel(
    val toolbar: Toolbar,
    val messages: Messages,
    val catalog: Catalog?,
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
    val breakpoints: Breakpoints,
    val toggles: LayoutToggles,
    val open: Map<String, Boolean>,
)
