plugins { id("library") }

dependencies {
    api(project(":core"))
    implementation(libs.snakeyaml.engine)

    testImplementation(libs.archunit)
}
