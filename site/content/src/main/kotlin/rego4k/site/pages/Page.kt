package rego4k.site.pages

import rego4k.site.codeblocks.CodeBlock

/**
 * A page of the site from a Markdown file: its [path] on the site (for example `/guides/library/`), its [title] and
 * [description] for the `head`, the [html] of its article, and the [codeBlocks] that it shows. The [moduleIndex] lists
 * the sections of the modules on the page. Only the page of the modules has them.
 */
class Page(
    val path: String,
    val title: String,
    val description: String,
    val html: String,
    val codeBlocks: List<CodeBlock>,
    val moduleIndex: List<ModuleGroup>,
)

/**
 * A `##` heading of a page, with the modules of its `###` sections: for example "Builtins", with
 * `rego4k-builtins-stdlib` and the other builtins modules. The `id` of the section of a module is its [artifactIds].
 */
class ModuleGroup(val heading: String, val artifactIds: List<String>)
