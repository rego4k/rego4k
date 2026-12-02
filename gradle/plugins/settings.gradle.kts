rootProject.name = "plugins"

// The devcontainer mounts the directory of the host. If the host and the devcontainer write to the same `build`
// directories, the Kotlin compiler of each one finds the outputs of the other machine (other absolute paths, another
// JDK) and compiles all the code again. Thus the devcontainer builds into its own Gradle home, at the path of the
// project: for example `~/.gradle/builds/workspace/packages/core/build`. The last part stays `build`, so tools that find
// test classes by the path `build/classes/.../test` still work.
if (System.getenv("DEVCONTAINER") == "true") {
    gradle.beforeProject { layout.buildDirectory.set(gradle.gradleUserHomeDir.resolve("builds${projectDir.absolutePath}/build")) }
}

dependencyResolutionManagement {
    repositories { gradlePluginPortal(); mavenCentral() }
    versionCatalogs { create("libs") { from(files("../libs.versions.toml")) } }
}
