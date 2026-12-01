pluginManagement {
    includeBuild("gradle/plugins") // the convention plugins: library, bench
}

rootProject.name = "rego4k"

dependencyResolutionManagement {
    repositories { mavenCentral() }
}

// Each directory below the root that has a `build.gradle.kts` is a module. `packages` holds the library modules.
// `verification` holds the modules that check the library. The name of a module is its path below `packages` or
// `verification`, with `-` between the parts: packages/core -> :core, packages/bundles/signing -> :bundles-signing,
// verification/benchmark -> :benchmark.
// `.claude` holds the git worktrees of agents. They are copies of this build, so Gradle must not search them.
val ignored = setOf("build", "gradle", "node_modules", ".git", ".gradle", ".idea", ".kotlin", ".bench-tools", ".claude")
rootDir.walkTopDown()
    .onEnter { it == rootDir || it.name !in ignored }
    .filter { it != rootDir && it.resolve("build.gradle.kts").isFile }
    .forEach { dir ->
        val name = dir.relativeTo(rootDir).invariantSeparatorsPath.substringAfter('/').replace('/', '-')
        include(name)
        project(":$name").projectDir = dir
    }
