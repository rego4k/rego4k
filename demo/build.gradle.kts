// The demo of the decision server: an application with pre-loaded bundles and pages to try them. It is not published,
// because it is outside `modules`. `./gradlew :demo:run` starts it on http://localhost:8181. `-Pport=<port>` chooses
// another port, and `--args=<dir>` shows the bundles of a directory.

import com.google.cloud.tools.jib.api.buildplan.ImageFormat
import com.google.cloud.tools.jib.gradle.JibTask

plugins {
    id("library")
    application
    alias(libs.plugins.jib)
}

application {
    applicationName = "rego4k-demo"
    mainClass.set("rego4k.demo.MainKt")
}

// The demo reads its bundles, its key, its styles and its images from `src/main/kotlin/rego4k/demo` (see `DemoFiles`).
// This task copies these files without the Kotlin sources. The distribution holds them in `files/`, and the image holds
// them in `/app/files`, so the installed demo does not need the source tree. The system property `rego4k.demo.files`
// gives the directory to the demo.
val demoFiles = tasks.register<Sync>("demoFiles") {
    from("src/main/kotlin/rego4k/demo") { exclude("**/*.kt") }
    includeEmptyDirs = false
    into(layout.buildDirectory.dir("demo-files"))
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
    testImplementation(project(":testing-junit"))
}
