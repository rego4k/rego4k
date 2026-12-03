plugins { id("library") }

dependencies {
    api(project(":testing-core"))
    api(libs.junit.jupiter.api)

    testImplementation(project(":builtins-stdlib-pure"))
}
