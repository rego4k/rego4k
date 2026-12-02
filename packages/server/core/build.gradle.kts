plugins { id("library") }

dependencies {
    api(project(":core"))
    api(project(":decisions-verification"))
    api(project(":bundles-core"))
    api(libs.http4k.core)
    api(libs.http4k.api.openapi)
    implementation(libs.http4k.format.kondor.json)

    testImplementation(project(":builtins-stdlib-pure"))
    testImplementation(libs.archunit)
}
