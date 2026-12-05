// A self-contained Java Spring Boot example that mounts rego4k's http4k server routes alongside Spring MVC.
// The build does not publish this module.

plugins { id("library") }

dependencies {
    implementation(project(":core"))
    implementation(project(":builtins-stdlib-pure"))
    implementation(project(":builtins-re2"))
    implementation(project(":bundles-core"))
    implementation(project(":server-policies"))
    implementation(project(":server-docs"))
    implementation(project(":server-shaking"))
    implementation(project(":server-debugger"))
    implementation(libs.http4k.bridge.servlet)
    implementation(libs.spring.boot.starter.web)

    testImplementation(libs.spring.boot.starter.test)
}
