package rego4k.demo.files

import java.io.File

/**
 * The files that the demo reads: the bundles, the signing key, the styles and the images. They are in the directory of
 * the package `rego4k.demo`. If the system property `rego4k.demo.files` is set, it gives the directory. Otherwise the
 * directory is `src/main/kotlin/rego4k/demo`, relative to the directory of the module, where Gradle runs the demo.
 *
 * The distribution of the demo holds a copy of the files in `files/` (see `build.gradle.kts`). Thus the installed demo
 * does not read the source tree.
 */
object DemoFiles {
    /** The directory of the files. Its directory `bundles/` holds the built-in bundles. */
    val directory = File(System.getProperty("rego4k.demo.files") ?: "src/main/kotlin/rego4k/demo")

    /** The file at [path] in the directory of the files, for example `pages/demo.css`. */
    fun file(path: String): File = directory.resolve(path)
}
