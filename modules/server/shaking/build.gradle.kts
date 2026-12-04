plugins { id("library") }

// The module declares volatile parts (`Rego4kVolatile`), and its packages use them. Thus the whole
// module opts in.
kotlin { compilerOptions { optIn.add("rego4k.optins.Rego4kVolatile") } }

dependencies {
    api(project(":server-core"))
    api(project(":server-debugger"))
    implementation(libs.http4k.web.datastar)
    implementation(libs.http4k.format.kondor.json)

    testImplementation(project(":builtins-re2"))
    testImplementation(project(":builtins-stdlib-pure"))
    testImplementation(libs.http4k.testing.webdriver.datastar)
    testImplementation(libs.archunit)
    testImplementation(libs.okeydoke)
}
