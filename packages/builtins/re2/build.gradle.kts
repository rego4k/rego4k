plugins { id("library") }

dependencies {
    api(project(":builtins-stdlib-pure"))
    implementation(libs.re2j)

    testImplementation(libs.archunit)
}
