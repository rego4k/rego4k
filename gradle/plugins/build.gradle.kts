plugins { `kotlin-dsl` }

dependencies {
    implementation(libs.kotlin.gradle.plugin)
    implementation(libs.pitest.gradle.plugin)
    implementation(libs.nmcp.gradle.plugin)
}
