plugins { id("bench") }

dependencies {
    implementation(project(":builtins-stdlib"))
    implementation(project(":builtins-impure"))
    implementation(project(":builtins-yaml"))
    implementation(libs.snakeyaml.engine)
    implementation(libs.graal.polyglot)
    implementation(libs.graal.wasm)
}
