plugins { id("lsp") }

dependencies {
    api(project(":core"))
    api(libs.lsp4j)
    implementation(project(":formatter"))
    implementation(project(":builtins-stdlib-pure"))
    implementation(project(":builtins-stdlib-provided"))
    implementation(project(":builtins-stdlib-impure"))
    implementation(project(":builtins-yaml"))

    testImplementation(libs.snakeyaml.engine)
    testImplementation(libs.archunit)
}
