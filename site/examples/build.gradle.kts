// The complete programs of the pages of the website. Each code example of Kotlin or Rego of a page is a part of a program
// or a test here, between `// example <name>` and `// example end`. The generator of the site (`site/content`) reads the examples from the
// sources of this module. The tests run each program and examine its result. The build does not publish the module.

plugins { id("library") }

dependencies {
    implementation(project(":core"))
    implementation(project(":builtins-stdlib-pure"))
    implementation(project(":builtins-stdlib-provided"))
    implementation(project(":builtins-stdlib-impure"))
    implementation(project(":builtins-yaml"))
    implementation(project(":http4k-json"))
    implementation(project(":bundles-core"))
    implementation(project(":signing-signer"))
    implementation(project(":server-policies"))
    implementation(project(":server-signing"))
    implementation(project(":server-debugger"))
    implementation(project(":server-docs"))
    implementation(project(":server-shaking"))
    implementation(project(":bundles-signing"))
    implementation(project(":builtins-http4k-send"))
    implementation(project(":testing-core"))
    implementation(project(":cli-core"))
    implementation(project(":cli-opa"))
    implementation(project(":opa-core"))
    implementation(project(":opa-embedded"))
    implementation(libs.http4k.format.moshi)
    implementation(libs.http4k.format.kondor.json)

    // The examples of the guide "Test your Rego with JUnit" are tests.
    testImplementation(project(":testing-junit"))
    // The test of the debugger of the docs uses its page as a user does.
    testImplementation(libs.http4k.testing.webdriver.datastar)
}
