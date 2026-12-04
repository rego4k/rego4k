package rego4k.debugger.tools.opa

import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.debugger.signals.Signals
import rego4k.debugger.tools.DebuggerTool
import rego4k.encodings.JsonReader
import rego4k.optins.Rego4kVolatile
import rego4k.values.Value

/**
 * The tools of the debugger by default. Each tool does what a command of OPA's command line does with the files of the
 * page: `opa fmt`, `opa test`, `opa parse`, `opa eval --explain full` and `opa eval --partial`.
 */
val OPA_TOOLS: List<DebuggerTool> = listOf(Formatting(), Tests(), ParsedModule, Explanations, PartialEvaluation)

/** The policy of the modules of the [signals], compiled with [rego]. */
@Rego4kVolatile fun policy(rego: Rego, signals: Signals): Rego.Policy =
    rego.compile(signals.files.filter { it.isModule }.associate { RegoFileName(it.name) to RegoFile(it.text) })

/** The document in the JSON [text], or null if the text is empty. If the text is not JSON, it throws a [JsonReader.JsonError]. */
@Rego4kVolatile fun document(text: String): Value? = text.takeIf { it.isNotBlank() }?.let(JsonReader::parse)
