plugins { id("fuzz") }

dependencies {
    implementation(project(":builtins-stdlib"))
    implementation(project(":builtins-impure"))
    implementation(project(":builtins-yaml"))
    implementation(libs.snakeyaml.engine)
}
