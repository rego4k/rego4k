plugins { id("library") }

dependencies {
    api(project(":core"))
    api(libs.http4k.format.core)

    testImplementation(project(":builtins-stdlib"))
    testImplementation(libs.http4k.format.jackson)
    testImplementation(libs.http4k.format.gson)
    testImplementation(libs.http4k.format.moshi)
    testImplementation(libs.archunit)
}
