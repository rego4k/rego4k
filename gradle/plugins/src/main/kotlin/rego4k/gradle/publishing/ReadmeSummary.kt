package rego4k.gradle.publishing

/**
 * The first sentence of the first paragraph below the title of a module [readme], as plain text. The POM of the module
 * uses it as its description. A link keeps only its text, and code loses its backticks.
 */
fun readmeSummary(readme: String): String {
    val paragraph = readme.lines().dropWhile { it.isBlank() || it.startsWith("#") }.takeWhile { it.isNotBlank() && !it.startsWith("- ") }
    val text = paragraph.joinToString(" ").replace(Regex("""\[([^]]*)]\([^)]*\)"""), "$1").replace("`", "")
    val sentence = Regex("""^.*?\.(?=\s|$)""").find(text)?.value ?: text
    return sentence.removeSuffix(":").removeSuffix(".") + "."
}
