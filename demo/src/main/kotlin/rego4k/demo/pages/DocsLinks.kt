package rego4k.demo.pages

/**
 * A link from a screen of the demo to a page of the site rego4k.dev: the [id] of the link element, its [label], and the
 * [path] of the page on the site, with an [anchor] of a heading or none. `DocsLinksTest` checks that the site has each
 * page and each anchor.
 */
data class DocsLink(val id: String, val label: String, val path: String, val anchor: String? = null) {
    /** The URL of the link, for example `https://rego4k.dev/docs/bundles/#tree-shaking`. */
    val href: String get() = SITE + path + (anchor?.let { "#$it" } ?: "")
}

/** The site of rego4k, where the links of [DocsLinks] go. */
const val SITE = "https://rego4k.dev"

/**
 * The links from the screens of the demo to the docs and the guides of rego4k.dev, in one place. If a page or a heading
 * of the site changes, change its link here.
 */
object DocsLinks {
    /** The list of the policies: the decision server that hosts them. */
    val POLICIES = DocsLink("docs-policies", "How the decision server works", "/docs/server/")

    /** The page of a policy: its bundle. */
    val POLICY = DocsLink("docs-policy", "How a bundle works", "/docs/bundles/")

    /** The page of the decisions: the hosted bundles of the decision server. */
    val DECISIONS = DocsLink("docs-decisions", "The bundles of the decision server", "/docs/server/", "the-hosted-bundles")

    /** The signed decision on the page of the decisions: the format of the statement. */
    val SIGNED_DECISION = DocsLink("docs-signed-decision", "The format of a signed decision", "/decision/v2/")

    /** The debugger in a replay. */
    val DEBUGGER = DocsLink("docs-debugger", "How the debugger works", "/docs/debugger/")

    /** The debugger while it edits: the editors, the files and the examples. */
    val EDITOR = DocsLink("docs-editor", "Step through a policy", "/guides/debugger/", "step-through-a-policy")

    /** The tree shaking page. */
    val SHAKING = DocsLink("docs-shaking", "How tree shaking works", "/docs/bundles/", "tree-shaking")

    /** The page of the OpenAPI descriptions: the modules of the decision server. */
    val OPENAPI = DocsLink("docs-openapi", "The modules of the server", "/docs/server/", "the-modules")

    /**
     * The modules of rego4k that the demo depends on: the projects of `dependencies` in `demo/build.gradle.kts`, as
     * artifacts. Each is a link to the section of the module on the page of the modules. The footer of each page shows
     * them, and `DocsLinksTest` checks that the list is the list of the build file.
     */
    val MODULES = listOf(
        "rego4k-server-policies", "rego4k-server-signing", "rego4k-signing-verifier", "rego4k-server-debugger",
        "rego4k-server-shaking", "rego4k-server-docs", "rego4k-builtins-stdlib", "rego4k-builtins-re2", "rego4k-builtins-http4k-send",
    ).map { DocsLink("module-$it", it, "/docs/modules/", it) }

    /** All the links. */
    val ALL = listOf(POLICIES, POLICY, DECISIONS, SIGNED_DECISION, DEBUGGER, EDITOR, SHAKING, OPENAPI) + MODULES
}
