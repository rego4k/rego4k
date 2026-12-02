plugins { id("bench") }

dependencies {
    implementation(project(":builtins-stdlib-pure"))
    implementation(project(":builtins-stdlib-provided"))
    implementation(project(":builtins-stdlib-impure"))
    implementation(project(":builtins-yaml"))
    implementation(libs.snakeyaml.engine)
    implementation(libs.graal.polyglot)
    implementation(libs.graal.wasm)
}
