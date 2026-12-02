plugins { id("library") }

dependencies {
    api(project(":core"))
    implementation(project(":builtins-stdlib-pure"))
    api(libs.http4k.core)
    api(libs.http4k.format.core)

    testImplementation(libs.http4k.format.jackson)
    testImplementation(libs.http4k.format.gson)
    testImplementation(libs.http4k.format.moshi)
    testImplementation(libs.http4k.format.kondor.json)
    testImplementation(project(":builtins-yaml"))
    testImplementation(libs.snakeyaml.engine)
    testImplementation(libs.archunit)
}
