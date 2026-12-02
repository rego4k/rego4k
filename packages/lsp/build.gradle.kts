plugins { id("lsp") }

dependencies {
    api(project(":core"))
    api(libs.lsp4j)
    implementation(project(":builtins-stdlib"))
    implementation(project(":builtins-impure"))
    implementation(project(":builtins-yaml"))

    testImplementation(libs.snakeyaml.engine)
    testImplementation(libs.archunit)
}
