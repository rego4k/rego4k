package rego4k.debugger.tools.opa

import rego4k.debugger.tools.DebuggerTool

/**
 * The tools of the debugger by default. Each tool does what a command of OPA's command line does with the files of the
 * page: `opa fmt`, `opa test` and `opa parse`.
 */
val OPA_TOOLS: List<DebuggerTool> = listOf(Formatting(), Tests(), ParsedModule)

