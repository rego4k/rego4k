plugins { id("bench") }

dependencies {
    implementation(project(":stdlib"))
    implementation(project(":yaml"))
    implementation(libs.snakeyaml.engine)
    implementation(libs.graal.polyglot)
    implementation(libs.graal.wasm)
}
