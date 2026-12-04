package rego4k.site.modules

/**
 * The libraries of the version catalog `gradle/libs.versions.toml`. A build file names a library by its accessor, for
 * example `libs.http4k.format.core` for the alias `http4k-format-core`. Each library of the catalog must have the form
 * `alias = { module = "group:artifact", ... }`. The catalog of rego4k has only this form. Thus the reader stops on a
 * library in another form, and does not lose it.
 */
class VersionCatalog(text: String) {
    private val modules: Map<String, String> = text.lines().map { it.trim() }
        .dropWhile { it != "[libraries]" }.drop(1).takeWhile { !it.startsWith("[") }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .associate { line ->
            val match = requireNotNull(library.matchEntire(line)) { "The site cannot read this library of the version catalog: $line" }
            "libs." + match.groupValues[1].replace('-', '.').replace('_', '.') to match.groupValues[2]
        }

    /** The coordinates `group:artifact` of the library with the [accessor], for example `libs.http4k.core`. */
    fun coordinates(accessor: String): String = requireNotNull(modules[accessor]) { "The version catalog has no library $accessor." }

    private companion object {
        /** A library: its alias and its module. Gradle makes the accessor from the alias, with `.` in place of `-` and `_`. */
        val library = Regex("""([\w-]+)\s*=\s*\{\s*module\s*=\s*"([^"]+)".*}""")
    }
}
