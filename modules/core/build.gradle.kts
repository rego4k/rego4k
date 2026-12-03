plugins { id("library") }

// Core declares the volatile parts (`Rego4kVolatile`), and almost each package of core uses them. Thus the whole
// module opts in, and a file of core does not need `@OptIn`.
kotlin { compilerOptions { optIn.add("rego4k.optins.Rego4kVolatile") } }

dependencies {
    implementation(libs.parser4k)

    testImplementation(libs.archunit)
}
