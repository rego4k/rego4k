pluginManagement {
    includeBuild("gradle/plugins") // the convention plugins: library, bench
}

rootProject.name = "rego4k"

dependencyResolutionManagement {
    repositories { mavenCentral() }
}

// Every directory below the root that has a build.gradle.kts is a module, named after its directory
// (packages/core -> :core), so names must be unique.
val ignored = setOf("build", "gradle", "node_modules")
rootDir.walkTopDown()
    .onEnter { it == rootDir || (it.name !in ignored && !it.name.startsWith(".")) }
    .filter { it != rootDir && it.resolve("build.gradle.kts").isFile }
    .forEach { dir ->
        include(dir.name)
        project(":${dir.name}").projectDir = dir
    }
