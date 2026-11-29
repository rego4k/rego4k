pluginManagement {
    includeBuild("gradle/plugins") // the convention plugins: library, bench
}

rootProject.name = "rego4k"

dependencyResolutionManagement {
    repositories { mavenCentral() }
}

// Each directory below the root that has a `build.gradle.kts` is a module.
// The module has the name of its directory (packages/core -> :core). Thus these names must be unique.
// `.tools` holds the modules that support the build, apart from the library modules in `packages`.
val ignored = setOf("build", "gradle", "node_modules", ".git", ".gradle", ".idea", ".kotlin", ".bench-tools")
rootDir.walkTopDown()
    .onEnter { it == rootDir || it.name !in ignored }
    .filter { it != rootDir && it.resolve("build.gradle.kts").isFile }
    .forEach { dir ->
        include(dir.name)
        project(":${dir.name}").projectDir = dir
    }
