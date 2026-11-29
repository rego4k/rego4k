plugins { id("bench") }

dependencies {
    implementation(project(":builtins"))
    implementation(project(":yaml"))
    implementation(libs.snakeyaml.engine)
    implementation(libs.graal.polyglot)
    implementation(libs.graal.wasm)
}
