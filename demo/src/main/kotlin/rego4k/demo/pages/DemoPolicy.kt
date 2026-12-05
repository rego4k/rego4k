package rego4k.demo.pages

import rego4k.debugger.signals.SourceFile
import rego4k.demo.bundles.DemoMetadata
import rego4k.demo.pages.decisions.DecisionKind
import java.net.URLEncoder

/**
 * A bundle of the demo as its pages show it: its [name], the [revision] of its manifest, its [metadata], and its
 * [files] from the catalog of the debugger: the modules, the data files as JSON and the example inputs. If the bundle
 * is [writable], the page of the decisions can save an input as a new example.
 */
internal class DemoPolicy(val name: String, val revision: String?, val metadata: DemoMetadata, val files: List<SourceFile>, val writable: Boolean) {
    /** The example inputs in the order of their names, for example `examples/alice-reads-a-report.input.json`. */
    val examples: List<SourceFile> get() = files.filter { it.isExample }.sortedBy { it.exampleName }

    /** The example input with the [name], for example `alice-reads-a-report`, or null if the bundle has no such example. */
    fun example(name: String): SourceFile? = examples.firstOrNull { it.exampleName == name }

    /** The Markdown description of the [example], `examples/<name>.md`, or null if the example has none. */
    fun description(example: SourceFile): String? = file(example.descriptionName)?.text

    /** The first Rego module of the bundle, or else its first file, or null if it has no files. The page of the policy shows it first. */
    val firstFile: SourceFile? get() = files.firstOrNull { it.isModule } ?: files.firstOrNull()

    /** The file with the path [name], for example `kubernetes/data.json`, or null if the bundle has no such file. */
    fun file(name: String): SourceFile? = files.firstOrNull { it.name == name }

    /** The path of the page of the policy. */
    val path: String get() = "/policies/$name"

    /** The path of the action that shows the [file] in the code view, for example `/policies/kubernetes/files/admission.rego`. */
    fun filePath(file: SourceFile): String = "$path/files/${file.name}"

    /** The path of the page of the decisions of the [kind], for example `/policies/kubernetes/signed-decisions`. */
    fun decisionsPath(kind: DecisionKind): String = path + kind.path

    /**
     * The URL of the page of the decisions of the [kind] with the input of the [example], for example
     * `/policies/kubernetes/decisions?example=compliant-pod`. Without an example, the page opens with the first one.
     */
    fun decisionsUrl(kind: DecisionKind, example: SourceFile?): String =
        decisionsPath(kind) + example?.let { "?example=${encode(it.exampleName)}" }.orEmpty()

    /** The path of the action that verifies the decision of the page of the signed decisions. */
    val verifyPath: String get() = "${decisionsPath(DecisionKind.SIGNED)}/verify"

    /** The path of the action that saves the input of the page of the decisions of the [kind] as a new example. */
    fun newExamplePath(kind: DecisionKind): String = "${decisionsPath(kind)}/examples"

    /** The path of the action that copies the [example] into the input of the page of the decisions of the [kind]. */
    fun examplePath(kind: DecisionKind, example: SourceFile): String = "${newExamplePath(kind)}/${example.exampleName}"

    /**
     * The path of the [decision][DemoMetadata.decision] of the [kind] in the REST API of the bundle, for example
     * `/bundles/default/v1/data/httpapi/authz/decision`.
     */
    fun apiPath(kind: DecisionKind): String = "/bundles/$name/${kind.api}/${metadata.decision}"

    /**
     * The query of the debugger: it binds the decision to the var `decision`, for example
     * `decision := data.httpapi.authz.decision`. The debugger shows the bindings of the vars of a query as its result.
     */
    val debuggerQuery: String get() = "decision := ${metadata.query}"

    /** The URL of the debugger with the files of the bundle, the [debuggerQuery] and the [example] as the input. */
    fun debuggerUrl(example: SourceFile): String =
        "$DEBUGGER?bundle=${encode(name)}&query=${encode(debuggerQuery)}&input=${encode(example.text)}"

    /** The URL of the tree shaking page with the bundle, and the [decision][DemoMetadata.decision] as the entrypoint. */
    val shakingUrl: String get() = "$SHAKING?bundle=${encode(name)}&entrypoint=${encode(metadata.decision)}"
}

/** The URL that opens the page of the decisions of the [kind] of the [bundle], for example `/decisions?bundle=kubernetes`. */
internal fun decisionsOf(kind: DecisionKind, bundle: String): String = "${kind.path}?bundle=${encode(bundle)}"

/** The path of the tree shaking page. Its query parameters `bundle` and `entrypoint` give the bundle and the entrypoint. */
internal const val SHAKING = "/shaking/"

/** The path that opens the debugger with the first bundle, its decision and its first example, ready for a click on Debug. */
internal const val DEBUG = "/debug"

/** The path of the page of the debugger. Its query parameters `bundle`, `query` and `input` give the files, the query and the input. */
internal const val DEBUGGER = "/debugger/"

private fun encode(text: String) = URLEncoder.encode(text, Charsets.UTF_8).replace("+", "%20")
