plugins { id("fuzz") }

dependencies {
    implementation(project(":stdlib"))
    implementation(project(":yaml"))
    implementation(libs.snakeyaml.engine)
}
