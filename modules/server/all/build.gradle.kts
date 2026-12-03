// The default decision server is a library, and also an application. See its README for the command that starts it.

plugins {
    id("library")
    application
}

application {
    applicationName = "rego4k-server"
    mainClass.set("rego4k.server.all.MainKt")
}

dependencies {
    api(project(":server-policies"))
    api(project(":server-signing"))
    api(project(":server-debugger"))
    api(project(":server-shaking"))
    api(project(":server-docs"))
    implementation(project(":builtins-stdlib-pure"))
    implementation(project(":builtins-stdlib-provided"))
    implementation(project(":builtins-stdlib-impure"))
    implementation(project(":builtins-yaml"))
}
