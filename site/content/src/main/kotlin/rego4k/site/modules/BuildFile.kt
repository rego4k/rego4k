package rego4k.site.modules

/**
 * The `build.gradle.kts` of a module, as the site reads it: a list of lines, not a Kotlin script. The reader knows only
 * the forms of a dependency that the build files of rego4k use, one on each line:
 * - `api(project(":core"))` and `implementation(project(":core"))`: a module of rego4k, by its Gradle project path;
 * - `api(libs.http4k.core)` and `implementation(libs.http4k.core)`: a library of the version catalog.
 *
 * Another line that calls `api`, `implementation`, `compileOnly`, `compileOnlyApi` or `runtimeOnly` stops the reader.
 * Thus a dependency in a new form cannot go missing from the site. A Gradle platform (the BOM, with the plugin
 * `java-platform`) has version constraints in place of dependencies, so the reader gives no dependencies for it.
 */
class BuildFile(text: String) {
    /** True if the module is a Gradle platform: a BOM, with version constraints and no code. */
    val isPlatform: Boolean = "`java-platform`" in text

    /**
     * The dependencies of the main source set, in the order of the build file: a project path, for example `:core`, or
     * the accessor of a library of the version catalog, for example `libs.http4k.core`.
     */
    val dependencies: List<String> = if (isPlatform) emptyList() else text.lines()
        .map { it.substringBefore("//").trim() }
        .filter { configuration.containsMatchIn(it) }
        .map { line ->
            val match = requireNotNull(dependency.matchEntire(line)) { "The site cannot read this dependency of a build file: $line" }
            match.groupValues[1].ifEmpty { match.groupValues[2] }
        }

    private companion object {
        /** A call to a configuration of the main source set. A call to `testImplementation` does not match. */
        val configuration = Regex("""(^|\W)(api|implementation|compileOnly|compileOnlyApi|runtimeOnly)\(""")

        /** The two forms of a dependency that the reader knows. */
        val dependency = Regex("""(?:api|implementation)\((?:project\("(:[\w-]+)"\)|(libs\.[\w.]+))\)""")
    }
}
