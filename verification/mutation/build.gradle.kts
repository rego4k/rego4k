plugins { id("mutation") }

dependencies {
    testImplementation(project(":fuzz"))
}
