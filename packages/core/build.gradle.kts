plugins { id("library") }

dependencies {
    api(libs.http4k.format.core)
    implementation(libs.parser4k)
    implementation(libs.snakeyaml.engine)
}
