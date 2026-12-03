pluginManagement {
    includeBuild("gradle/plugins") // the convention plugins: library, published
}

rootProject.name = "rego4k"

// The devcontainer mounts the directory of the host. If the host and the devcontainer write to the same `build`
// directories, the Kotlin compiler of each one finds the outputs of the other machine (other absolute paths, another
// JDK) and compiles all the code again. Thus the devcontainer builds into its own Gradle home, at the path of the
// project: for example `~/.gradle/builds/workspace/packages/core/build`. The last part stays `build`, so tools that find
// test classes by the path `build/classes/.../test` still work.
if (System.getenv("DEVCONTAINER") == "true") {
    gradle.beforeProject { layout.buildDirectory.set(gradle.gradleUserHomeDir.resolve("builds${projectDir.absolutePath}/build")) }
}

dependencyResolutionManagement {
    repositories { mavenCentral() }
}

// Each directory below the root that has a `build.gradle.kts` is a module. `packages` holds the library modules.
// `verification` holds the modules that check the library. The name of a module is its path below `packages` or
// `verification`, with `-` between the parts: packages/core -> :core, packages/bundles/signing -> :bundles-signing,
// verification/benchmark -> :benchmark.
// `.claude` holds the git worktrees of agents. They are copies of this build, so Gradle must not search them. `src` holds
// the sources of a module, not modules.
val ignored = setOf("build", "gradle", "node_modules", ".git", ".gradle", ".idea", ".kotlin", ".bench-tools", ".claude", "src")

/**
 * The directories below [dir] that have a `build.gradle.kts`. This script calls `listFiles` itself, and does not use
 * `walkTopDown`. Thus the configuration cache records the content of each directory that the search lists: a new module
 * makes Gradle configure the build again. The cache does not see the calls in the Kotlin library.
 */
fun modules(dir: File): List<File> = dir.listFiles().orEmpty().filter { it.isDirectory && it.name !in ignored }.flatMap { child ->
    listOfNotNull(child.takeIf { it.resolve("build.gradle.kts").isFile }) + modules(child)
}

modules(rootDir).forEach { dir ->
    val name = dir.relativeTo(rootDir).invariantSeparatorsPath.substringAfter('/').replace('/', '-')
    include(name)
    project(":$name").projectDir = dir
}
