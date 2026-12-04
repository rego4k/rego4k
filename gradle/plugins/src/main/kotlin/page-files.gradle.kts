// The files of the web pages of a module: the JavaScript and the CSS in `src/main/kotlin`, next to the Kotlin code that
// reads them. A module has no `resources` source set. The task `pageFiles` copies the files to an output directory of
// the main source set. Thus the classes, the jar and the tests have them, and the code reads them from the classpath in
// any working directory.

plugins { java }

val pageFiles = tasks.register<Sync>("pageFiles") {
    description = "Copies the JavaScript and the CSS of the pages to the classpath"
    from("src/main/kotlin") { include("**/*.js", "**/*.css") }
    includeEmptyDirs = false
    into(layout.buildDirectory.dir("page-files"))
}
sourceSets.named("main") { output.dir(mapOf("builtBy" to pageFiles), layout.buildDirectory.dir("page-files")) }
