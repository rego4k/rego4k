package rego4k.server.shaking.pages

import kotlinx.html.FlowContent
import kotlinx.html.a
import kotlinx.html.TABLE
import kotlinx.html.button
import kotlinx.html.dataList
import kotlinx.html.div
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.header
import kotlinx.html.id
import kotlinx.html.label
import kotlinx.html.li
import kotlinx.html.main
import kotlinx.html.nav
import kotlinx.html.option
import kotlinx.html.section
import kotlinx.html.select
import kotlinx.html.span
import kotlinx.html.table
import kotlinx.html.title
import kotlinx.html.td
import kotlinx.html.tr
import kotlinx.html.ul
import rego4k.bundles.shaking.dryruns.DryRun
import rego4k.bundles.shaking.dryruns.DryRunFile
import rego4k.bundles.shaking.dryruns.KeptRule
import rego4k.debugger.components.DebuggerComponents
import rego4k.debugger.components.on
import rego4k.debugger.components.scrollPageIntoView
import rego4k.debugger.models.Action
import rego4k.debugger.models.Explorer
import rego4k.debugger.pages.explorerRows
import rego4k.debugger.signals.SourceFile

// The HTML of the tree shaking page. The explorer and the code view are the components of the debugger. Each button
// sends a Datastar `@post` to a path relative to the page, and the response replaces the element `shaking`.

/** The part of the page that an action of the user changes. On a narrow screen, the page scrolls to it. */
enum class Changed {
    /** The dry run, below the status line. */
    DRY_RUN,

    /** The file in the code view. */
    FILE,
}

/**
 * The element with the id `shaking`: the form, the status line, and the explorer, the code view and the summary of the
 * dry run. [changed] is the part that the last action changed, or null for a new page.
 */
fun FlowContent.shaking(components: DebuggerComponents, model: ShakingModel, changed: Changed?) {
    div {
        id = "shaking"
        header {
            h1 { +"Tree shaking" }
            form(model)
            views(model.state.view)
        }
        status(model)
        model.dryRun?.let { dryRun ->
            val index = model.state.file.coerceIn(0, maxOf(0, dryRun.files.size - 1))
            main("ide") {
                if (changed == Changed.DRY_RUN) scrollPageIntoView()
                nav("explorer") { explorer(components, dryRun, index) }
                section("sources") {
                    if (changed == Changed.FILE) scrollPageIntoView()
                    dryRun.files.getOrNull(index)?.let { source(components, it, model.state.view) }
                }
                section("panels") {
                    dryRun.files.getOrNull(index)?.let { keptRules(it, model.keptRules) }
                    summary(dryRun)
                }
            }
        }
    }
}

/** The bundle, and the field of the entrypoints with a list of the packages and rules of the bundle. */
private fun FlowContent.form(model: ShakingModel) {
    label {
        +"Bundle "
        select {
            id = "bundle"
            attributes["data-bind"] = PageState.BUNDLE
            attributes["data-on:change"] = "@post('${ShakingPage.BUNDLE}')"
            for (name in model.bundles) option { value = name; selected = name == model.state.bundle; +name }
        }
    }
    div("entrypoints") {
        label {
            htmlFor = "entrypoint"
            +"Entrypoints"
        }
        entrypointField(model.state)
    }
    dataList {
        id = "entrypoint-list"
        for (entrypoint in model.entrypoints) option { value = entrypoint }
    }
}

/** The switch between the dry run and the shaken text. */
private fun FlowContent.views(chosen: View) {
    div("views") {
        for (view in View.entries) {
            button(classes = if (view == chosen) "chosen" else null) {
                id = "view-${view.signal}"
                on(Action("${ShakingPage.VIEWS}/${view.signal}"))
                +view.label
            }
        }
    }
}

/** A line that tells what the page shows, or the error of tree shaking. */
private fun FlowContent.status(model: ShakingModel) {
    div(if (model.error != null) "status error" else "status") {
        id = "status"
        val dryRun = model.dryRun
        +when {
            model.error != null -> model.error
            dryRun == null -> "The bundle has no rules and no data to shake."
            else -> "Tree shaking for ${model.state.entrypoints.joinToString(", ")} keeps ${dryRun.keptLines} lines, deletes ${dryRun.deletedLines} " +
                "and adds ${dryRun.addedLines}. It keeps ${dryRun.keptFiles} files and removes ${dryRun.removedFiles}. "
        }
        if (dryRun != null) {
            a(model.state.url()) {
                id = "link"
                title = "The URL of the page with this bundle, these entrypoints and this file"
                +"Link to this view"
            }
        }
    }
}

/** The explorer of the files of the [dryRun], with the file at the [index] focused. A removed file is struck through. */
private fun FlowContent.explorer(components: DebuggerComponents, dryRun: DryRun, index: Int) {
    val files = dryRun.files.map { SourceFile(it.path, it.original) }
    val removed = dryRun.files.indices.filter { dryRun.files[it].removed }.toSet()
    val rows = explorerRows(files, index, emptySet(), removed, { Action("${ShakingPage.FILES}/$it") }) { null }
    with(components) { explorer(Explorer(rows)) }
}

/** The path and the numbers of lines of the [file], and the file in the [view]. */
private fun FlowContent.source(components: DebuggerComponents, file: DryRunFile, view: View) {
    div("file-title") {
        id = "file-title"
        +"${file.path}: ${file.keptLines} lines kept, ${file.deletedLines} deleted, ${file.addedLines} added"
        if (file.removed) +". Tree shaking removes the file."
    }
    when {
        view == View.DRY_RUN -> with(components) { code(dryRunView(file)) }
        file.removed -> div("removed-file") { id = "code"; +"The shaken bundle does not have this file." }
        else -> with(components) { code(shakenView(file)) }
    }
}

/**
 * The rules of the [file] that the shaken bundle keeps, each with its rows, its first line, and the entrypoints that
 * reach it (see `Bundle.keptRules`). Thus the user sees which entrypoint keeps each rule.
 */
private fun FlowContent.keptRules(file: DryRunFile, keptRules: List<KeptRule>) {
    div("panel") {
        h2 { +"Kept rules" }
        val rules = keptRules.filter { it.path == file.path }
        val lines = file.original.split('\n')
        if (rules.isEmpty()) div("note") { id = "kept-rules"; +"The shaken bundle keeps no rule of this file." }
        else ul("kept-rules") {
            id = "kept-rules"
            for (rule in rules) {
                li {
                    div("rule") {
                        span("rows") { +rule.rows.run { if (first == last) "$first" else "$first-$last" } }
                        span("head") { +lines.getOrElse(rule.rows.first - 1) { "" }.trim() }
                    }
                    div("reached-by") {
                        for (entrypoint in rule.entrypoints) span("chip") { +entrypoint }
                    }
                }
            }
        }
    }
}

/** The numbers of lines and files, the builtins of the shaken bundle, and the legend of the marks. */
private fun FlowContent.summary(dryRun: DryRun) {
    div("panel") {
        h2 { +"Counts" }
        table("counts") {
            id = "counts"
            count("kept-lines", "Lines kept", dryRun.keptLines)
            count("deleted-lines", "Lines deleted", dryRun.deletedLines)
            count("added-lines", "Lines added", dryRun.addedLines)
            count("kept-files", "Files kept", dryRun.keptFiles)
            count("removed-files", "Files removed", dryRun.removedFiles)
        }
    }
    div("panel") {
        h2 { +"Builtins (${dryRun.builtins.size})" }
        ul("builtins") {
            id = "builtins"
            for (builtin in dryRun.builtins) li { +builtin }
        }
    }
    div("panel") {
        h2 { +"Legend" }
        div("code legend") {
            id = "legend"
            legendLine("line", "1", "A kept line: the shaken bundle has it.")
            legendLine("line deleted", "2", "A deleted line: the shaken bundle does not have it.")
            legendLine("line added", "+", "An added line: only the shaken bundle has it.")
        }
        ul("files") { li("file removed") { +"policy.rego"; span("note") { +" a removed file" } } }
    }
}

private fun TABLE.count(id: String, label: String, count: Int) {
    tr {
        td { +label }
        td("number") { this.id = id; +count.toString() }
    }
}

/** A line of the legend, with the [classes] of a line of the code view. */
private fun FlowContent.legendLine(classes: String, number: String, text: String) {
    div(classes) {
        span("number") { +number }
        span("text") { +text }
    }
}
