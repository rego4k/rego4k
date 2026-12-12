// The root project has no code. It declares the Jib plugin, which only `demo` applies. Thus the class loader of the
// root holds Jib, and each project shares one class loader for the Kotlin plugin. Otherwise Gradle loads the Kotlin
// plugin again for `demo` and warns about it.
buildscript {
    dependencies {
        // Jib 3.5.5 asks for versions of these libraries that have known vulnerabilities.
        constraints {
            classpath("com.fasterxml.jackson.core:jackson-core:2.23.0")
            classpath("com.fasterxml.jackson.core:jackson-databind:2.23.0")
            classpath("com.google.guava:guava:33.8.0-jre")
            classpath("org.apache.commons:commons-lang3:3.22.0")
        }
    }
}

plugins {
    alias(libs.plugins.jib) apply false
}
