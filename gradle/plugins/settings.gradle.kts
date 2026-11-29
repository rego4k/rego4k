rootProject.name = "plugins"

dependencyResolutionManagement {
    repositories { gradlePluginPortal(); mavenCentral() }
    versionCatalogs { create("libs") { from(files("../libs.versions.toml")) } }
}
