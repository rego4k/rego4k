plugins { id("library") }

dependencies {
    api(project(":builtins-stdlib"))
    implementation(libs.re2j)

    testImplementation(libs.archunit)
}
