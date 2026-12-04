package rego4k.site.modules

import java.io.File
import java.util.Properties

/**
 * The published modules of the [repository]: each directory below `modules` with a `build.gradle.kts`. The names come
 * from the same rules as the build:
 * - `settings.gradle.kts` names the Gradle project of a directory by its path below `modules`, with `-` between the
 *   parts: `modules/builtins/stdlib-pure` is `:builtins-stdlib-pure`.
 * - The convention plugin `published` gives it the artifact `rego4k-` and the project name: `rego4k-builtins-stdlib-pure`.
 * - `gradle.properties` holds the group.
 */
class Modules(repository: File) {
    private val root = repository.resolve("modules")
    private val group = Properties().apply { repository.resolve("gradle.properties").reader().use { load(it) } }.getProperty("group")
    private val catalog = VersionCatalog(repository.resolve("gradle/libs.versions.toml").readText())
    private val directories = root.walkTopDown().onEnter { it.name != "build" && it.name != "src" }
        .filter { it.name == "build.gradle.kts" }.map { it.parentFile }.sortedBy { it.path }.toList()

    /** The artifact of each module, by its Gradle project path, for example `:core` to `rego4k-core`. */
    private val artifacts = directories.associate { ":" + projectName(it) to "rego4k-" + projectName(it) }

    /** Each module, by its artifact id. */
    val byArtifactId: Map<String, Module> = directories.associate { directory ->
        val buildFile = BuildFile(directory.resolve("build.gradle.kts").readText())
        val artifactId = "rego4k-" + projectName(directory)
        artifactId to Module(directory.relativeTo(repository).invariantSeparatorsPath, group, artifactId, buildFile.isPlatform, buildFile.dependencies.map(::dependency))
    }

    private fun projectName(directory: File) = directory.relativeTo(root).invariantSeparatorsPath.replace('/', '-')

    private fun dependency(name: String): Dependency =
        if (name.startsWith(":")) Dependency.OnModule(requireNotNull(artifacts[name]) { "No module of modules/ is the project $name." })
        else Dependency.OnLibrary(catalog.coordinates(name))
}
