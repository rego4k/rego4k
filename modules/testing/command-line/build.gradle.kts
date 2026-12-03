// `opa test` with rego4k is a library, and also an application. See its README for the command that starts it.

plugins {
    id("library")
    application
}

application {
    applicationName = "rego4k-test"
    mainClass.set("rego4k.testing.commandline.MainKt")
}

dependencies {
    api(project(":testing-core"))
    implementation(project(":builtins-stdlib-pure"))
    implementation(project(":builtins-stdlib-provided"))
    implementation(project(":builtins-stdlib-impure"))
    implementation(project(":builtins-yaml"))
}
