plugins { id("library") }

dependencies {
    api(project(":server"))
    api(project(":debugger"))

    testImplementation(project(":builtins-stdlib-pure"))
    testImplementation(libs.http4k.testing.webdriver.datastar)
}
