plugins { id("library") }

dependencies {
    api(project(":core"))

    testImplementation(libs.snakeyaml.engine)
    testImplementation(libs.http4k.format.jackson)
    testImplementation(libs.http4k.format.gson)
    testImplementation(libs.http4k.format.moshi)
}
