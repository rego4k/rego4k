plugins { id("library") }

dependencies {
    api(project(":core"))
    implementation(libs.snakeyaml.engine)
}
