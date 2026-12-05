package rego4k.site.pages

/** A link to a page of the site: the [path] of the page and its short [label]. */
class Entry(val path: String, val label: String)

/** A group of the pages of the docs in the sidebar: its [heading] and its [entries]. */
class Section(val heading: String, val entries: List<Entry>)

/**
 * The pages of the site that come from Markdown, in the order of the navigation. The file `pages/guides/library.md` is
 * the page `/guides/library/`, and `pages/docs/index.md` is the page `/docs/`. Each Markdown file must have an entry
 * here, and each entry a file.
 */
object Contents {
    val guides = listOf(
        Entry("/guides/", "Guides"),
        Entry("/guides/library/", "Use the library"),
        Entry("/guides/java/", "Use rego4k from Java"),
        Entry("/guides/server/", "Build a decision server"),
        Entry("/guides/junit/", "Test Rego with JUnit"),
        Entry("/guides/debugger/", "The debugger and the demo"),
    )

    val reference = listOf(
        Entry("/why/", "Why rego4k"),
        Entry("/builtins/", "Builtins: pure, provided and impure"),
        Entry("/signed-decisions/", "Signed decisions"),
        Entry("/decision/v3/", "The format of a signed decision"),
        Entry("/modules/", "Modules"),
        Entry("/divergences/", "Divergences from OPA"),
        Entry("/gaps/", "Gaps"),
        Entry("/verification/", "Testing and verification"),
        Entry("/opa-latest/", "The latest release of OPA"),
        Entry("/project/", "Build and contribute"),
    )

    /**
     * The pages of the docs, in the sections of their sidebar. The docs are the technical reference. Each block of code
     * on a page of the docs comes from a program of `site/examples`.
     */
    val docs = listOf(
        Section("Start", listOf(Entry("/docs/", "Overview"), Entry("/docs/modules/", "Modules"))),
        Section(
            "The engine",
            listOf(
                Entry("/docs/engine/", "Rego and its parts"),
                Entry("/docs/values/", "Values and conversion"),
                Entry("/docs/queries/", "Queries and results"),
                Entry("/docs/builtins/", "Builtins"),
            ),
        ),
        Section("Policies", listOf(Entry("/docs/bundles/", "Bundles"), Entry("/docs/testing/", "Tests of Rego"))),
        Section(
            "Servers",
            listOf(
                Entry("/docs/server/", "The decision server"),
                Entry("/docs/signing/", "Signed decisions and inputs"),
                Entry("/docs/debugger/", "The debugger"),
            ),
        ),
        Section("Tools", listOf(Entry("/docs/cli/", "The command line"), Entry("/docs/opa/", "OPA and rego4k"))),
    )

    /** The path of the section of the module [artifactId] in the docs, for example `/docs/modules/#rego4k-core`. */
    fun module(artifactId: String): String = "/docs/modules/#$artifactId"

    /** True if the page at [path] is a page of the docs. */
    fun isDocs(path: String): Boolean = path.startsWith("/docs/")

    /**
     * The path on the site of the Markdown file at [relativePath] below `pages/`, for example `/decision/v3/` for
     * `decision/v3.md`. A file `index.md` is the page of its directory: `docs/index.md` is `/docs/`.
     */
    fun path(relativePath: String): String {
        val name = relativePath.removeSuffix(".md")
        return "/" + if (name == "index" || name.endsWith("/index")) name.removeSuffix("index") else "$name/"
    }
}
