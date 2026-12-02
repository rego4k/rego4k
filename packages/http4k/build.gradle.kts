plugins { id("library") }

dependencies {
    api(project(":core"))
    api(libs.http4k.core)
    api(libs.http4k.format.core)

    testImplementation(project(":builtins-stdlib-pure"))
    testImplementation(libs.http4k.format.jackson)
    testImplementation(libs.http4k.format.gson)
    testImplementation(libs.http4k.format.moshi)
    testImplementation(project(":builtins-yaml"))
    testImplementation(libs.snakeyaml.engine)
    testImplementation(libs.archunit)
}
