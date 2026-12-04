package rego4k.site.modules

/** A dependency of the main source set of a module (`api` or `implementation`): a module of rego4k, or a library. */
sealed interface Dependency {
    /** The module of rego4k with the Maven artifact [artifactId], for example `rego4k-core`. */
    class OnModule(val artifactId: String) : Dependency

    /** The library with the Maven [coordinates] `group:artifact`, without a version, for example `org.http4k:http4k-core`. */
    class OnLibrary(val coordinates: String) : Dependency
}
