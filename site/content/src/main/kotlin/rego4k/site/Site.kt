package rego4k.site

import rego4k.site.codeblocks.CodeBlock
import rego4k.site.examples.Examples
import rego4k.site.home.HomePage
import rego4k.site.layouts.Layout
import rego4k.site.markdown.Declarations
import rego4k.site.markdown.Markdown
import rego4k.site.markdown.ModuleChips
import rego4k.site.modules.ModuleFacts
import rego4k.site.modules.Modules
import rego4k.site.pages.Contents
import rego4k.debugger.scripts.Script
import rego4k.optins.Rego4kVolatile
import java.io.File

/**
 * The website rego4k.dev, from the files of this module in [module]: the Markdown pages in `pages/`, the prose of the
 * home page in `home/`, the examples in the programs of `site/examples` and `site/examples-spring-boot` (next to this
 * module) and in the build files of the test sources (`src/test/kotlin`), and the design system in `design-system/`.
 * The facts of each module on the page of the modules come from the build files of the repository ([ModuleFacts]).
 */
class Site(private val module: File) {
    private val examples = Examples.read(
        module.resolve("../.."),
        module.resolve("src/test/kotlin"),
        module.resolve("../examples/src"),
        module.resolve("../examples-spring-boot/src"),
    )
    private val modules = Modules(module.resolve("../.."))
    private val facts = ModuleFacts(modules)
    private val markdown = Markdown(examples, Declarations(module.resolve("../..")), ModuleChips(modules.byArtifactId.keys))
    private val home = HomePage(examples, markdown, module.resolve("home"))
    private val pages = module.resolve("pages").let { dir ->
        dir.walkTopDown().filter { it.isFile }.sortedBy { it.path }
            .map { markdown.page(Contents.path(it.relativeTo(dir).invariantSeparatorsPath), facts.expand(it.readText())) }.toList()
    }

    init {
        val paths = pages.map { it.path }.toSet()
        val listed = (Contents.guides + Contents.reference + Contents.docs.flatMap { it.entries }).map { it.path }.toSet()
        require(paths == listed) { "Each page needs an entry in Contents, and each entry a page. Pages without an entry: ${paths - listed}. Entries without a page: ${listed - paths}." }
    }

    /** The HTML of each page, by its path on the site, for example `/` and `/guides/library/`. */
    val html: Map<String, String> = mapOf("/" to home.html()) + pages.associate { it.path to Layout.article(it) }

    /** The code blocks of each page, by the path of the page. */
    val codeBlocks: Map<String, List<CodeBlock>> = mapOf("/" to home.codeBlocks) + pages.associate { it.path to it.codeBlocks }

    /** The names of the examples of `site/examples` and of the build files of the test sources. */
    val exampleNames: Set<String> get() = examples.names

    /**
     * Writes the site into [output]: the pages as `index.html` files, the styles, the tokens and the assets of the
     * design system, the scripts `datastar.js` and `theme-switch.js` of the debugger (see `Script`), and each image of
     * [screenshots] in `images/`. It deletes [output] first. The task `screenshots` of
     * the demo takes the screenshots on each build, for example `debugger-light.png` and `debugger-dark.png`.
     */
    @OptIn(Rego4kVolatile::class)
    fun write(output: File, screenshots: File) {
        output.deleteRecursively()
        html.forEach { (path, html) -> output.resolve(path.removePrefix("/") + "index.html").apply { parentFile.mkdirs() }.writeText(html) }
        module.resolve("src/main/kotlin/rego4k/site/layouts/site.css").copyTo(output.resolve("site.css"))
        val designSystem = module.resolve("design-system")
        designSystem.resolve("tokens.css").copyTo(output.resolve("design-system/tokens.css"))
        designSystem.resolve("assets").copyRecursively(output.resolve("design-system/assets"))
        designSystem.resolve("fonts").copyRecursively(output.resolve("design-system/fonts"))
        for (script in listOf(Script.DATASTAR, Script.THEME_SWITCH)) output.resolve(script.fileName).writeText(script.text)
        screenshots.listFiles { file -> file.extension == "png" }.orEmpty().forEach { it.copyTo(output.resolve("images/${it.name}")) }
    }
}
