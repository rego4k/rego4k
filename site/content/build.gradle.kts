// The website https://rego4k.dev. The generator in `src/main/kotlin` writes the pages from the Markdown in `pages/` and
// `home/`, with the design system in `design-system/`. `./gradlew :site-content:site` writes the site to `build/site`, and the
// workflow `site` publishes that directory. The tests build the site, and run each example of code that a page shows,
// except the examples of the guides: they are parts of the programs in `site/examples`, and its tests run them.
// The site is not a library, so the build does not publish it.

import rego4k.gradle.arguments.DirectoryArgument

plugins { id("library") }

/**
 * The files that the generator reads, by their paths from the directory of this module. The examples are in the test
 * sources, and in the programs of the guides.
 */
val sources = mapOf(
    "pages" to "pages",
    "home" to "home",
    "designSystem" to "design-system",
    "examples" to "src/test/kotlin",
    "guideExamples" to "../examples/src",
)

// The screenshots of the site: the task `screenshots` of the demo takes them with Playwright on each build.
val screenshots = configurations.dependencyScope("screenshots")
val screenshotFiles = configurations.resolvable("screenshotFiles") { extendsFrom(screenshots.get()) }
dependencies { screenshots(project(path = ":demo", configuration = "screenshots")) }

val site = layout.buildDirectory.dir("site")
tasks.register<JavaExec>("site") {
    description = "Writes the website to build/site, with the screenshots of the demo"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("rego4k.site.MainKt")
    args(site.get().asFile.absolutePath)
    jvmArgumentProviders.add(DirectoryArgument("rego4k.site.screenshots", layout.dir(screenshotFiles.map { it.singleFile })))
    sources.forEach { (name, dir) -> inputs.dir(dir).withPropertyName(name).withPathSensitivity(PathSensitivity.RELATIVE) }
    outputs.dir(site)
}

// The tests build the site from the same files as the task `site`. The examples of the tests are sources of the tests already.
tasks.test {
    sources.filterKeys { it != "examples" }.forEach { (name, dir) -> inputs.dir(dir).withPropertyName(name).withPathSensitivity(PathSensitivity.RELATIVE) }
}

// The checks of each page in a headless browser (`BrowserTest`), with a screenshot of each page, width and colour scheme
// in `.scratch/site-shots/` of the repository. Look at the screenshots before the site goes out.
tasks.register<Test>("shots") {
    description = "Checks each page in a headless browser, and saves its screenshots to .scratch/site-shots"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform()
    filter { includeTestsMatching("rego4k.site.BrowserTest") }
    systemProperty("rego4k.site.shots", rootDir.resolve(".scratch/site-shots").absolutePath)
    outputs.upToDateWhen { false }
    maxHeapSize = "2g"
    testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.commonmark)
    implementation(libs.commonmark.ext.gfm.tables)
    implementation(libs.commonmark.ext.heading.anchor)
    implementation(libs.kotlinx.html)

    // The examples of the pages run in the tests, with the modules that they show.
    testImplementation(project(":builtins-stdlib-pure"))
    testImplementation(project(":builtins-stdlib-provided"))
    testImplementation(project(":builtins-stdlib-impure"))
    testImplementation(project(":builtins-yaml"))
    testImplementation(project(":builtins-http4k-send"))
    testImplementation(project(":http4k-json"))
    testImplementation(project(":bundles-core"))
    testImplementation(project(":signing-signer"))
    testImplementation(project(":server-policies"))
    testImplementation(project(":server-debugger"))
    testImplementation(testFixtures(project(":server-debugger")))
    testImplementation(libs.http4k.format.jackson)
}
