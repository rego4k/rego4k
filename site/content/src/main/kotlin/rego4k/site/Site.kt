package rego4k.site

import rego4k.site.codeblocks.CodeBlock
import rego4k.site.examples.Examples
import rego4k.site.home.HomePage
import rego4k.site.layouts.Layout
import rego4k.site.markdown.Markdown
import rego4k.site.pages.Contents
import java.io.File

/**
 * The website rego4k.dev, from the files of this module in [module]: the Markdown pages in `pages/`, the prose of the
 * home page in `home/`, the examples in the test sources (`src/test/kotlin`) and in the programs of the guides
 * (`site/examples`, next to this module), and the design system in `design-system/`.
 */
class Site(private val module: File) {
    private val examples = Examples.read(module.resolve("../.."), module.resolve("src/test/kotlin"), module.resolve("../examples/src"))
    private val markdown = Markdown(examples)
    private val home = HomePage(examples, markdown, module.resolve("home"))
    private val pages = module.resolve("pages").let { dir ->
        dir.walkTopDown().filter { it.isFile }.sortedBy { it.path }
            .map { markdown.page(Contents.path(it.relativeTo(dir).invariantSeparatorsPath), it.readText()) }.toList()
    }

    init {
        val paths = pages.map { it.path }.toSet()
        val listed = (Contents.guides + Contents.reference + Contents.docs.flatMap { it.entries }).map { it.path }.toSet()
        require(paths == listed) { "Each page needs an entry in Contents, and each entry a page. Pages without an entry: ${paths - listed}. Entries without a page: ${listed - paths}." }
    }

    /** The HTML of each page, by its path on the site, for example `/` and `/guides/library/`. */
    val html: Map<String, String> = mapOf("/" to home.html()) + pages.associate { it.path to Layout.article(it) }

    /** Each code block of each page. */
    val codeBlocks: List<CodeBlock> = home.codeBlocks + pages.flatMap { it.codeBlocks }

    /** Each code block of each page of the docs, by the path of its page. */
    val docsCodeBlocks: Map<String, List<CodeBlock>> = pages.filter { Contents.isDocs(it.path) }.associate { it.path to it.codeBlocks }

    /** The names of the examples of the test sources and of the programs of the guides. */
    val exampleNames: Set<String> get() = examples.names

    /**
     * Writes the site into [output]: the pages as `index.html` files, the styles, the tokens and the assets of the
     * design system, and each image of [screenshots] in `images/`. It deletes [output] first. The task `screenshots` of
     * the demo takes the screenshots on each build, for example `debugger.png`.
     */
    fun write(output: File, screenshots: File) {
        output.deleteRecursively()
        html.forEach { (path, html) -> output.resolve(path.removePrefix("/") + "index.html").apply { parentFile.mkdirs() }.writeText(html) }
        module.resolve("src/main/kotlin/rego4k/site/layouts/site.css").copyTo(output.resolve("site.css"))
        val designSystem = module.resolve("design-system")
        designSystem.resolve("tokens.css").copyTo(output.resolve("design-system/tokens.css"))
        designSystem.resolve("assets").copyRecursively(output.resolve("design-system/assets"))
        designSystem.resolve("fonts").copyRecursively(output.resolve("design-system/fonts"))
        screenshots.listFiles { file -> file.extension == "png" }.orEmpty().forEach { it.copyTo(output.resolve("images/${it.name}")) }
    }
}
