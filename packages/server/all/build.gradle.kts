plugins { id("server") }

dependencies {
    api(project(":server-policies"))
    api(project(":server-signing"))
    api(project(":server-debugger"))
    implementation(project(":builtins-stdlib-pure"))
    implementation(project(":builtins-stdlib-provided"))
    implementation(project(":builtins-stdlib-impure"))
    implementation(project(":builtins-yaml"))
}
