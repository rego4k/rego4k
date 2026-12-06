package rego4k.debugger.server

import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.a
import kotlinx.html.aside
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.form
import kotlinx.html.head
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.lang
import kotlinx.html.li
import kotlinx.html.meta
import kotlinx.html.span
import kotlinx.html.style
import kotlinx.html.title
import kotlinx.html.ul
import kotlinx.html.unsafe
import rego4k.debugger.components.PageFrame
import java.net.URLEncoder

/**
 * Builds the [PageFrame] around the debugger for a [DebugSession]: a suite summary bar with Previous/Next navigation,
 * Failure/Step 1 quick-jump links, a collapsible package-grouped sidebar of all failed rules with one-line failure
 * hints, and action buttons to continue or wait for the full test suite.
 */
internal fun sessionFrame(
    failures: List<FailedTest>,
    selectedIndex: Int,
    atStart: Boolean,
    summary: SuiteSummary?,
    allowWaitForSuite: Boolean,
    filter: String,
): PageFrame {
    val selected = failures[selectedIndex]
    val indexed = failures.mapIndexed { index, test -> index to test }
    val visible = indexed.filter { (_, test) -> test.matches(filter) }
    val visiblePos = visible.indexOfFirst { (index, _) -> index == selectedIndex }
    val prevIndex = if (visiblePos > 0) visible[visiblePos - 1].first else null
    val nextIndex = if (visiblePos >= 0 && visiblePos < visible.lastIndex) visible[visiblePos + 1].first else null
    val grouped = visible.groupBy { (_, test) -> test.pkg }
    val pageTitle = if (failures.size > 1) "${failures.size} failed tests: ${selected.fullName}" else selected.fullName

    return PageFrame { page ->
        lang = "en"
        head {
            meta(charset = "utf-8")
            meta(name = "viewport", content = "width=device-width, initial-scale=1")
            title("$pageTitle - ${page.title} - rego4k")
            page.head(this)
            style { unsafe { raw(SESSION_CSS) } }
        }
        body(classes = "test-debug") {
            attributes["data-signals:_failures"] = "true"
            div(classes = "test-debug-bar") {
                div(classes = "test-debug-left") {
                    button(type = ButtonType.button, classes = "bar-btn toggle-failures") {
                        id = "toggle-failures"
                        attributes["data-on:click"] = "\$_failures = !\$_failures"
                        +"Failed rules (${failures.size})"
                    }
                    if (summary != null) {
                        div(classes = "suite-counts") {
                            id = "suite-summary"
                            span(classes = "badge fail") { +"${summary.failed} failed" }
                            span(classes = "badge pass") { +"${summary.passed} passed" }
                            if (summary.skipped > 0) span(classes = "badge skipped") { +"${summary.skipped} skipped" }
                        }
                    } else {
                        span(classes = "single-title") { +"Failed test: ${selected.fullName}" }
                    }
                }
                div(classes = "test-debug-center") {
                    if (failures.size > 1) {
                        navLink("prev-failure", "Prev", prevIndex?.let { testUrl(it, atStart, filter) })
                        span(classes = "failure-counter") {
                            id = "failure-counter"
                            val shownPos = if (visiblePos >= 0) visiblePos + 1 else selectedIndex + 1
                            val shownTotal = if (visible.isNotEmpty()) visible.size else failures.size
                            +"$shownPos / $shownTotal"
                        }
                        navLink("next-failure", "Next", nextIndex?.let { testUrl(it, atStart, filter) })
                    }
                    div(classes = "step-jump") {
                        a(href = testUrl(selectedIndex, atStart = false, filter), classes = if (!atStart) "pill active" else "pill") {
                            id = "jump-failure"
                            +"Failure step"
                        }
                        a(href = testUrl(selectedIndex, atStart = true, filter), classes = if (atStart) "pill active" else "pill") {
                            id = "jump-start"
                            +"Step 1"
                        }
                    }
                }
                div(classes = "test-debug-actions") {
                    if (allowWaitForSuite) {
                        form(action = "_wait_for_suite", method = FormMethod.post) {
                            button(type = ButtonType.submit, classes = "bar-btn secondary") {
                                id = "wait-for-suite"
                                +"Run rest of suite"
                            }
                        }
                    }
                    form(action = "_continue", method = FormMethod.post) {
                        button(type = ButtonType.submit, classes = "bar-btn primary") {
                            id = "continue-run"
                            +"Continue test run"
                        }
                    }
                }
            }
            div(classes = "test-debug-workspace") {
                aside(classes = "failed-tests-panel") {
                    id = "failed-tests-panel"
                    attributes["data-show"] = "\$_failures"
                    if (failures.size > 1) {
                        form(action = "/", method = FormMethod.get, classes = "failure-filter") {
                            input(classes = "filter-input") {
                                id = "failure-filter"
                                name = "q"
                                value = filter
                                placeholder = "Filter failed rules..."
                                attributes["autocomplete"] = "off"
                            }
                            button(type = ButtonType.submit, classes = "bar-btn") {
                                id = "apply-filter"
                                +"Filter"
                            }
                            if (filter.isNotEmpty()) {
                                a(href = testUrl(selectedIndex, atStart, ""), classes = "clear-filter") {
                                    id = "clear-filter"
                                    +"Clear"
                                }
                            }
                        }
                    }
                    if (visible.isEmpty()) {
                        div(classes = "filter-empty") { +"No failed rules match \"$filter\"." }
                    } else {
                        for ((pkg, group) in grouped) {
                            div(classes = "failure-group") {
                                div(classes = "failure-pkg") {
                                    span(classes = "pkg-name") { +(pkg.ifEmpty { "(query)" }) }
                                    span(classes = "pkg-count") { +"${group.size}" }
                                }
                                ul(classes = "failure-list") {
                                    for ((index, test) in group) {
                                        li {
                                            a(
                                                href = testUrl(index, atStart = false, filter),
                                                classes = if (index == selectedIndex) "failure-item selected" else "failure-item",
                                            ) {
                                                id = "failed-test-$index"
                                                div(classes = "failure-head") {
                                                    span(classes = "badge ${test.outcome.lowercase()}") { +test.outcome }
                                                    span(classes = "failure-name") { +test.name }
                                                }
                                                if (test.location.isNotEmpty()) {
                                                    div(classes = "failure-loc") { +test.location }
                                                }
                                                if (test.reason.isNotEmpty()) {
                                                    div(classes = "failure-reason") { +test.reason }
                                                }
                                                if (test.output.isNotEmpty()) {
                                                    div(classes = "failure-output") { +"print: ${test.output.lineSequence().first()}" }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                div(classes = "test-debug-main") { page.content(this) }
            }
        }
    }
}

private fun FlowContent.navLink(id: String, label: String, href: String?) {
    if (href != null) {
        a(href = href, classes = "bar-btn nav-link") {
            this.id = id
            +label
        }
    } else {
        span(classes = "bar-btn nav-link disabled") {
            this.id = id
            +label
        }
    }
}

private fun testUrl(index: Int, atStart: Boolean, filter: String): String {
    val params = ArrayList<String>(3)
    params += "test=$index"
    if (atStart) params += "at=start"
    if (filter.isNotEmpty()) params += "q=${URLEncoder.encode(filter, Charsets.UTF_8)}"
    return "/?${params.joinToString("&")}"
}

private val SESSION_CSS = """
body.test-debug { display: flex; flex-direction: column; height: 100%; margin: 0; background: var(--bg); color: var(--text); font: 13px/1.4 var(--sans); }
.test-debug-bar { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 8px 16px; padding: 6px 12px; background: var(--panel); border-bottom: 1px solid var(--border); flex: 0 0 auto; }
.test-debug-left, .test-debug-center, .test-debug-actions { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
.test-debug-actions form { margin: 0; }
.suite-counts { display: flex; align-items: center; gap: 6px; }
.single-title { font-family: var(--mono); font-size: 12px; }
.badge { display: inline-block; padding: 1px 6px; border-radius: var(--radius); font: 600 11px var(--mono); }
.badge.fail, .badge.error { background: color-mix(in srgb, var(--error) 16%, transparent); color: var(--error); }
.badge.pass { background: color-mix(in srgb, var(--accent) 16%, transparent); color: var(--accent); }
.badge.skipped { background: var(--current); color: var(--muted); }
.bar-btn { display: inline-flex; align-items: center; padding: 4px 10px; border: 1px solid var(--border); border-radius: var(--radius); background: var(--bg); color: var(--text); font: inherit; font-weight: 600; text-decoration: none; cursor: pointer; }
.bar-btn:hover { background: var(--current); }
.bar-btn.primary { background: var(--accent); color: var(--accent-text); border-color: var(--accent); }
.bar-btn.primary:hover { filter: brightness(1.06); }
.bar-btn.disabled { opacity: 0.45; cursor: default; pointer-events: none; }
.failure-counter { font-family: var(--mono); font-size: 12px; color: var(--muted); }
.step-jump { display: inline-flex; border: 1px solid var(--border); border-radius: var(--radius); overflow: hidden; }
.step-jump .pill { padding: 3px 8px; font-size: 12px; text-decoration: none; color: var(--muted); background: var(--bg); }
.step-jump .pill.active { background: var(--current); color: var(--text); font-weight: 600; }
.step-jump .pill:hover { color: var(--text); }
.test-debug-workspace { flex: 1 1 auto; min-height: 0; display: flex; }
.failed-tests-panel { width: 290px; flex: 0 0 290px; border-right: 1px solid var(--border); background: var(--panel); overflow-y: auto; padding: 8px; display: flex; flex-direction: column; gap: 10px; }
.failure-filter { display: flex; gap: 4px; align-items: center; margin: 0; }
.filter-input { flex: 1 1 auto; min-width: 0; padding: 4px 8px; border: 1px solid var(--border); border-radius: var(--radius); background: var(--bg); color: var(--text); font: inherit; }
.clear-filter { font-size: 12px; color: var(--muted); text-decoration: none; padding: 0 4px; }
.clear-filter:hover { color: var(--text); }
.filter-empty { color: var(--muted); font-size: 12px; padding: 8px 4px; }
.failure-group { display: flex; flex-direction: column; gap: 4px; }
.failure-pkg { display: flex; align-items: center; justify-content: space-between; gap: 6px; padding: 2px 6px; font: 600 11px var(--mono); color: var(--muted); text-transform: none; }
.pkg-count { padding: 0 5px; border-radius: var(--radius); background: var(--current); font-size: 11px; }
.failure-list { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 4px; }
.failure-item { display: block; padding: 6px 8px; border: 1px solid var(--border); border-radius: var(--radius); background: var(--bg); color: var(--text); text-decoration: none; }
.failure-item:hover { background: var(--current); }
.failure-item.selected { background: var(--current); border-color: var(--accent); box-shadow: inset 3px 0 var(--accent); }
.failure-head { display: flex; align-items: center; gap: 6px; }
.failure-name { font-family: var(--mono); font-size: 12px; font-weight: 600; overflow-wrap: anywhere; }
.failure-loc { margin-top: 2px; font-family: var(--mono); font-size: 11px; color: var(--muted); overflow-wrap: anywhere; }
.failure-reason { margin-top: 3px; font-family: var(--mono); font-size: 11px; color: var(--error); overflow-wrap: anywhere; }
.failure-output { margin-top: 2px; font-family: var(--mono); font-size: 11px; color: var(--muted); overflow-wrap: anywhere; }
.test-debug-main { flex: 1 1 auto; min-width: 0; min-height: 0; display: flex; flex-direction: column; }
@media (max-width: 900px) {
  .test-debug-workspace { flex-direction: column; }
  .failed-tests-panel { width: auto; flex: 0 0 auto; max-height: 35vh; border-right: 0; border-bottom: 1px solid var(--border); }
}
""".trimIndent()
