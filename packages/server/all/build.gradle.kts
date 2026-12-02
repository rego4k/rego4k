plugins { id("library") }

dependencies {
    api(project(":server-policies"))
    api(project(":server-signing"))
    api(project(":server-debugger"))
}
