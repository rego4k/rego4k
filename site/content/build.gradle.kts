// The website https://rego4k.dev. The generator in `src/main/kotlin` writes the pages from the Markdown in `pages/` and
// `home/`, with the design system in `design-system/`. `./gradlew :site-content:site` writes the site to `build/site`, and the
// workflow `site` publishes that directory. The tests build the site and check it. Each example of code that a page shows
// is a part of a program in `site/examples`, and its tests run it. Only the build files are examples of the tests here.
// The site is not a library, so the build does not publish it.

import rego4k.gradle.arguments.DirectoryArgument

plugins { id("library") }

/**
 * The files that the generator reads, by their paths from the directory of this module. The examples are in the
 * programs of `site/examples`, and the build files are in the test sources.
 */
val sources = mapOf(
    "pages" to "pages",
    "home" to "home",
    "designSystem" to "design-system",
    "buildFiles" to "src/test/kotlin",
    "examples" to "../examples/src",
    "springBootExamples" to "../examples-spring-boot/src",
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
    // `layout.dir` does not carry the task that builds the screenshots, so the task also depends on the files.
    dependsOn(screenshotFiles)
    jvmArgumentProviders.add(DirectoryArgument("rego4k.site.screenshots", layout.dir(screenshotFiles.map { it.singleFile })))
    sources.forEach { (name, dir) -> inputs.dir(dir).withPropertyName(name).withPathSensitivity(PathSensitivity.RELATIVE) }
    outputs.dir(site)
}

// The tests build the site from the same files as the task `site`. The build files of the tests are sources of the tests already.
tasks.test {
    sources.filterKeys { it != "buildFiles" }.forEach { (name, dir) -> inputs.dir(dir).withPropertyName(name).withPathSensitivity(PathSensitivity.RELATIVE) }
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
    // The site serves the Datastar client and the web component `<theme-switch>` of the debugger (`Script`), and
    // writes the script of the theme before the first paint (`Themes.FIRST_PAINT`).
    implementation(project(":server-debugger"))

    // The browser of the tests of the pages (`BrowserTest`).
    testImplementation(testFixtures(project(":server-debugger")))
}
