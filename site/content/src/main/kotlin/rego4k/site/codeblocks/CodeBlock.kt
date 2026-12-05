package rego4k.site.codeblocks

import rego4k.site.examples.Example
import rego4k.site.examples.Examples

/**
 * A block of code on a page, in the [language] of its Markdown fence, for example `kotlin`, `java`, `rego`, `sh` or
 * `json`. A block shows an [example] of `site/examples`, `site/examples-spring-boot` or a test, or its own [code].
 *
 * Kotlin, Java, Rego and a Gradle build file (`gradle`) must be an example, so a test compiles and runs each of them.
 * A block of another language, for example `sh`, `json` or `text`, can hold its own text.
 */
class CodeBlock private constructor(val language: String, val code: String, val example: Example?) {
    /**
     * The HTML of the block: the code on a green block, with the [caption] and the [note] above it. By default, the
     * caption is `build.gradle.kts` for a Gradle build file, and the name of the file of an example in the language of
     * the block, for example `authz.rego`. Else the caption is the language, for example `rego` for Rego in a Kotlin
     * test. The [layoutClass] places the block in a layout, for example `band-example` in a band of the home
     * page. Below the code of an example, a link goes to its lines in the file on GitHub. If the block has a [shorter]
     * version, each line that the shorter version does not have is marked as deleted.
     */
    fun html(caption: String = defaultCaption, note: String? = null, layoutClass: String? = null, shorter: CodeBlock? = null): String =
        "<figure class=\"${listOfNotNull("code", layoutClass).joinToString(" ")}\"><figcaption><span>${Colours.escape(caption)}</span>" +
            (note?.let { "<span>${Colours.escape(it)}</span>" } ?: "") +
            "</figcaption><pre><code>${if (shorter == null) Colours.html(language, code) else linesOf(shorter)}</code></pre>" +
            (example?.let { "<a class=\"code-source\" href=\"${it.url}\">${Colours.escape(it.file.name)}, lines ${it.lines.first} to ${it.lines.last}, on GitHub</a>" } ?: "") +
            "</figure>"

    /** The HTML of each line of the code. The lines of [shorter] are lines of this block, in the same order. */
    private fun linesOf(shorter: CodeBlock): String {
        val kept = ArrayDeque(shorter.code.lines())
        val html = code.lines().joinToString("") { line ->
            val deleted = line != kept.firstOrNull()
            if (!deleted) kept.removeFirst()
            "<span class=\"line${if (deleted) " deleted" else ""}\">${Colours.html(language, line)}\n</span>"
        }
        require(kept.isEmpty()) { "The shorter version has lines that the block does not have: $kept" }
        return html
    }

    private val defaultCaption get() = when {
        language == "gradle" -> "build.gradle.kts"
        example != null && example.file.extension == extensions.getOrDefault(language, language) -> example.file.name
        else -> language
    }

    companion object {
        /** The extension of the files of a language, if it is not the name of the language. */
        private val extensions = mapOf("kotlin" to "kt")

        /** The languages that must be an example: the code of a program, or a build file. */
        private val examplesOnly = setOf("kotlin", "java", "rego", "gradle")

        /** The block that shows the example with the [name] of [examples], in the [language]. */
        fun example(language: String, name: String, examples: Examples): CodeBlock = examples[name].let { CodeBlock(language, it.code, it) }

        /**
         * The block of a Markdown fence: the [info] string after the fence, and the [literal] text in the fence. The
         * info string is the language, and the name of an example if the block shows one: ```` ```kotlin library-compile ````.
         * Then the fence holds no text.
         */
        fun fenced(info: String, literal: String, examples: Examples): CodeBlock {
            val words = info.trim().split(Regex("\\s+"))
            val language = words.first()
            val name = words.getOrNull(1)
            require(words.size <= 2) { "A code block has a language and the name of an example, not \"$info\"." }
            require(language.isNotEmpty()) { "A code block must name its language:\n$literal" }
            if (name == null) {
                require(language !in examplesOnly) { "A $language block must name an example of `site/examples`, so that a test runs it:\n$literal" }
                return CodeBlock(language, literal.trimEnd(), null)
            }
            require(literal.isBlank()) { "The block of the example \"$name\" must hold no text: the example gives it." }
            return example(language, name, examples)
        }
    }
}
