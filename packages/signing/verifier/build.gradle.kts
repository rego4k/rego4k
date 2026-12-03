plugins { id("library") }

dependencies {
    api(project(":signing-utils"))

    testImplementation(project(":signing-signer"))
    testImplementation(project(":builtins-stdlib-pure"))
    testImplementation(libs.archunit)
}
