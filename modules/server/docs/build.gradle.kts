plugins { id("library") }

dependencies {
    api(project(":server-core"))
    api(libs.kotlinx.html)

    testImplementation(libs.http4k.testing.webdriver.datastar)
}
