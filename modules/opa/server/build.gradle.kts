plugins { id("library") }

dependencies {
    api(project(":opa-core"))
    api(libs.http4k.core)
}
