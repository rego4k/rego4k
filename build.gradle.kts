// The root project has no code. It declares the Jib plugin, which only `demo` applies. Thus the class loader of the
// root holds Jib, and each project shares one class loader for the Kotlin plugin. Otherwise Gradle loads the Kotlin
// plugin again for `demo` and warns about it.
plugins {
    alias(libs.plugins.jib) apply false
}
