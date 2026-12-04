plugins { id("library") }

dependencies {
    api(project(":core"))
    api(libs.http4k.format.core)

    testImplementation(project(":builtins-re2"))
    testImplementation(project(":builtins-stdlib-pure"))
    testImplementation(libs.http4k.format.jackson)
    testImplementation(libs.http4k.format.gson)
    testImplementation(libs.http4k.format.moshi)
    testImplementation(libs.http4k.format.kondor.json)
    testImplementation(libs.archunit)
}
