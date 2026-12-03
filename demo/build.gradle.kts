// The demo of the decision server: an application with pre-loaded bundles and pages to try them. It is not published,
// because it is outside `modules`. `./gradlew :demo:run` starts it on http://localhost:8181. `-Pport=<port>` chooses
// another port, and `--args=<dir>` shows the bundles of a directory.

import com.google.cloud.tools.jib.api.buildplan.ImageFormat
import com.google.cloud.tools.jib.gradle.JibTask
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import rego4k.gradle.arguments.DirectoryArgument

plugins {
    id("library")
    application
    alias(libs.plugins.jib)
}

application {
    applicationName = "rego4k-demo"
    mainClass.set("rego4k.demo.MainKt")
}

// The demo reads its files from one directory (see `DemoFiles`). This task makes it: the bundles, the key and the styles
// of `src/main/kotlin/rego4k/demo` without the Kotlin sources, and in `design-system/` the tokens, the assets and the
// fonts of the design system of the site (`site/content/design-system`). Thus the demo has no copy of the design system in its
// sources. The system property `rego4k.demo.files` gives the directory to the demo. `run` and the tests read it in the
// build directory. The distribution holds it in `files/`, and the image holds it in `/app/files`.
val demoFilesDirectory = layout.buildDirectory.dir("demo-files")
val demoFiles = tasks.register<Sync>("demoFiles") {
    from("src/main/kotlin/rego4k/demo") { exclude("**/*.kt") }
    from("../site/content/design-system") {
        include("tokens.css", "assets/**", "fonts/**")
        into("design-system")
    }
    includeEmptyDirs = false
    into(demoFilesDirectory)
}

tasks.withType<Test>().configureEach {
    dependsOn(demoFiles)
    jvmArgumentProviders.add(DirectoryArgument("rego4k.demo.files", demoFilesDirectory))
}

// The checks of each page in a headless browser (`BrowserTest`), with a screenshot of each page, width and colour scheme
// in `.scratch/demo-shots/` of the repository. Look at the screenshots after a change of the styles.
tasks.register<Test>("shots") {
    description = "Checks each page in a headless browser, and saves its screenshots to .scratch/demo-shots"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform()
    filter { includeTestsMatching("rego4k.demo.BrowserTest") }
    systemProperty("rego4k.demo.shots", rootDir.resolve(".scratch/demo-shots").absolutePath)
    outputs.upToDateWhen { false }
    maxHeapSize = "2g"
    testLogging { events("failed"); exceptionFormat = TestExceptionFormat.FULL }
}

// The screenshots of the website (https://rego4k.dev). `screenshots` starts the demo on a free port, steps through a
// bundle in the debugger with Playwright and Chromium, and saves the images to `build/screenshots`. The site takes them
// from the configuration `screenshots` on each build, so they show the debugger as it is. Without Chromium, the task
// prints why and takes no screenshot, unless `-PrequireScreenshots` requires them (the workflow `site` does).
// `installChromium` installs the Chromium of Playwright, with the packages that it needs on Linux.
val screenshotsDirectory = layout.buildDirectory.dir("screenshots")
val screenshots = tasks.register<JavaExec>("screenshots") {
    description = "Takes the screenshots of the website from the demo, with Playwright, into build/screenshots"
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("rego4k.demo.screenshots.ScreenshotsKt")
    dependsOn(demoFiles)
    jvmArgumentProviders.add(DirectoryArgument("rego4k.demo.files", demoFilesDirectory))
    args(screenshotsDirectory.get().asFile.absolutePath, providers.gradleProperty("requireScreenshots").isPresent.toString())
    environment("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")   // installChromium installs it
    outputs.dir(screenshotsDirectory)
    outputs.upToDateWhen { false }
}
tasks.register<JavaExec>("installChromium") {
    description = "Installs the Chromium of Playwright, for the task screenshots"
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.microsoft.playwright.CLI")
    args("install", "--with-deps", "chromium")
}
configurations.consumable("screenshots") {
    outgoing.artifact(screenshotsDirectory) { builtBy(screenshots) }
}

distributions {
    main {
        contents {
            from(demoFiles) { into("files") }
        }
    }
}

// The image of the demo for the container stack of Heroku. `jibBuildTar` writes it to `build/jib-image.tar`,
// `jibDockerBuild` gives it to a local Docker, and `jib` pushes it to `-Djib.to.image=<registry>/<repository>`.
jib {
    from {
        image = "eclipse-temurin:21-jre"
        platforms { platform { os = "linux"; architecture = "amd64" } }
    }
    to {
        image = "rego4k-demo"
        // The registry of Heroku takes the user `_` and an API key of Heroku as the password.
        auth {
            username = "_"
            setPassword(providers.environmentVariable("HEROKU_API_KEY"))
        }
    }
    container {
        format = ImageFormat.Docker
        // Heroku runs the image's command as the arguments of its entrypoint. With Jib's default, the command is the
        // entrypoint itself, so the demo got `java ... rego4k.demo.MainKt` as its arguments and crashed on the port
        // "java". Thus the image keeps the entrypoint of the base image, and the java command is the image's command.
        entrypoint = listOf("INHERIT")
        args = listOf("java", "-Drego4k.demo.files=/app/files", "-cp", "/app/resources:/app/classes:/app/libs/*", "rego4k.demo.MainKt")
        // A basic dyno has 512 MB. The heap gets 300 MB. The rest is for the metaspace, the code cache and the
        // threads. The serial collector uses the least memory. The JVM reads these options from `JAVA_TOOL_OPTIONS`,
        // so a config var of Heroku with the same name replaces them. An option in the command would win over it.
        environment = mapOf(
            "JAVA_TOOL_OPTIONS" to "-Xmx300m -Xss512k -XX:MaxMetaspaceSize=128m -XX:+UseSerialGC -XX:CICompilerCount=2",
        )
        // Heroku sets the environment variable PORT. Without it, the demo uses the port 8181.
        ports = listOf("8181")
    }
    extraDirectories {
        paths { path { setFrom(demoFiles.map { it.destinationDir }); into = "/app/files" } }
    }
}

// The tasks of Jib keep the project, so the configuration cache cannot store them (Jib 3.5.5). A build with one of them
// does not use the configuration cache. `check` does not use them.
tasks.withType<JibTask>().configureEach {
    notCompatibleWithConfigurationCache("Jib 3.5.5 keeps the project in its tasks")
    dependsOn(demoFiles)
}

// `-Pport=<port>` gives the port. `--args="<dir> --port <port> --host <host>"` gives all the options (see `Options`). Gradle
// runs the demo in the directory of the module, so give an absolute path of a directory.
tasks.named<JavaExec>("run") {
    dependsOn(demoFiles)
    jvmArgumentProviders.add(DirectoryArgument("rego4k.demo.files", demoFilesDirectory))
    args(findProperty("port")?.let { listOf("--port", it.toString()) }.orEmpty())
}

dependencies {
    implementation(project(":server-policies"))
    implementation(project(":server-signing"))
    implementation(project(":server-debugger"))
    implementation(project(":server-shaking"))
    implementation(project(":server-docs"))
    implementation(project(":builtins-stdlib-pure"))
    implementation(project(":builtins-stdlib-provided"))
    implementation(project(":builtins-stdlib-impure"))
    implementation(project(":builtins-yaml"))
    implementation(project(":builtins-http4k-send"))
    implementation(libs.http4k.web.datastar)
    implementation(libs.kotlinx.html)

    testImplementation(libs.http4k.testing.webdriver.datastar)
    testImplementation(testFixtures(project(":server-debugger")))
    testImplementation(project(":testing-junit"))
    testImplementation(libs.playwright)
}
