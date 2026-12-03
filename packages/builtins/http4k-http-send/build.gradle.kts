plugins { id("library") }

dependencies {
    api(project(":core"))
    implementation(project(":builtins-stdlib-pure"))
    api(libs.http4k.core)

    testImplementation(project(":builtins-yaml"))
    testImplementation(libs.snakeyaml.engine)
    testImplementation(libs.archunit)
}
