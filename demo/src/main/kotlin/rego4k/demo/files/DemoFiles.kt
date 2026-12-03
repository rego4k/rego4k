package rego4k.demo.files

import java.io.File

/**
 * The files that the demo reads: the bundles, the signing key, the styles, and in `design-system/` the tokens, the
 * assets and the fonts of the design system of the site. The task `demoFiles` of `build.gradle.kts` writes them into
 * one directory, and the system property `rego4k.demo.files` gives it. `./gradlew :demo:run` and the tests set the
 * property to the directory in the build directory. The distribution of the demo holds the directory in `files/`, and
 * the image holds it in `/app/files`. Thus the demo does not read the source tree.
 */
object DemoFiles {
    /** The directory of the files. Its directory `bundles/` holds the built-in bundles. */
    val directory = File(
        System.getProperty("rego4k.demo.files")
            ?: error("The system property rego4k.demo.files must give the directory of the files of the demo. ./gradlew :demo:demoFiles writes it."),
    )

    /** The file at [path] in the directory of the files, for example `pages/demo.css`. */
    fun file(path: String): File = directory.resolve(path)
}
