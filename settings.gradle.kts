pluginManagement {
    includeBuild("gradle/plugins") // the convention plugins: library, published
}

rootProject.name = "rego4k"

// Dependency locking: a lock file pins the version of each dependency, transitive dependencies included. A resolution
// of a configuration without a lock state fails (`STRICT`). In each project, `buildscript-gradle.lockfile` locks the
// plugins of the build file, and `gradle.lockfile` locks the other configurations. `just lock` writes the lock files again.
// The classpath of this script is not locked: it is empty, because this script applies no plugin. Gradle 9.9.3 cannot
// lock it: the lock state of the version catalog replaces its lock state in `settings-gradle.lockfile`.
// The settings turn on the locks, not the `library` plugin: Gradle resolves the plugins of a build file before it applies them.
gradle.beforeProject {
    buildscript.dependencyLocking { lockAllConfigurations(); lockMode = LockMode.STRICT }
    dependencyLocking { lockAllConfigurations(); lockMode = LockMode.STRICT }
}
// The task `dependencies` resolves the configurations of one project. This task resolves the configurations of all the
// projects, and of the build of the convention plugins. `./gradlew allDependencies --write-locks` writes all the lock
// files again.
gradle.rootProject {
    tasks.register("allDependencies") {
        description = "Shows the dependencies of each project"
        dependsOn(allprojects.map { "${it.path.removeSuffix(":")}:dependencies" })
        dependsOn(gradle.includedBuild("plugins").task(":dependencies"))
    }
}

// The devcontainer mounts the directory of the host. If the host and the devcontainer write to the same `build`
// directories, the Kotlin compiler of each one finds the outputs of the other machine (other absolute paths, another
// JDK) and compiles all the code again. Thus the devcontainer builds into its own Gradle home, at the path of the
// project: for example `~/.gradle/builds/workspace/modules/core/build`. The last part stays `build`, so tools that find
// test classes by the path `build/classes/.../test` still work.
if (System.getenv("DEVCONTAINER") == "true") {
    gradle.beforeProject { layout.buildDirectory.set(gradle.gradleUserHomeDir.resolve("builds${projectDir.absolutePath}/build")) }
}

dependencyResolutionManagement {
    repositories { mavenCentral() }
}

// Each directory below the root that has a `build.gradle.kts` is a module. `modules` holds the library modules.
// `verification` holds the modules that check the library. The name of a module is its path below `modules` or
// `verification`, with `-` between the parts: modules/core -> :core, modules/bundles/signing -> :bundles-signing,
// verification/benchmark -> :benchmark. `demo` holds the demo of the server, an application: demo -> :demo. `site` holds
// the website: the name of a module below `site` keeps `site`: site/content -> :site-content, site/examples -> :site-examples.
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
    val path = dir.relativeTo(rootDir).invariantSeparatorsPath
    val name = (if (path.substringBefore('/') in setOf("modules", "verification")) path.substringAfter('/') else path).replace('/', '-')
    include(name)
    project(":$name").projectDir = dir
}
