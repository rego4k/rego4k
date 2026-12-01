plugins { id("library") }

dependencies {
    implementation(libs.asm.tree)
    implementation(libs.asm.commons)
    implementation(libs.kotlin.metadata.jvm)
}
