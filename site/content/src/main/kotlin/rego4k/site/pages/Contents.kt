package rego4k.site.pages

/** A link to a page of the site: the [path] of the page and its short [label]. */
class Entry(val path: String, val label: String)

/**
 * The pages of the site that come from Markdown, in the order of the navigation. The file `pages/guides/library.md` is
 * the page `/guides/library/`. Each Markdown file must have an entry here, and each entry a file.
 */
object Contents {
    val guides = listOf(
        Entry("/guides/library/", "Use the library"),
        Entry("/guides/server/", "Build a decision server"),
        Entry("/guides/junit/", "Test Rego with JUnit"),
        Entry("/guides/debugger/", "The debugger and the demo"),
    )

    val reference = listOf(
        Entry("/why/", "Why rego4k"),
        Entry("/builtins/", "Builtins: pure, provided and impure"),
        Entry("/signed-decisions/", "Signed decisions"),
        Entry("/decision/v1/", "The format of a signed decision"),
        Entry("/modules/", "Modules"),
        Entry("/divergences/", "Divergences from OPA"),
        Entry("/gaps/", "Gaps"),
        Entry("/verification/", "Testing and verification"),
        Entry("/project/", "Build and contribute"),
    )

    /** The path on the site of the Markdown file at [relativePath] below `pages/`, for example `/decision/v1/` for `decision/v1.md`. */
    fun path(relativePath: String): String = "/" + relativePath.removeSuffix(".md") + "/"
}
