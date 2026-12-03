package rego4k.site

import java.io.File

/**
 * Writes the website into the directory of the argument, with the screenshots of the directory of the system property
 * `rego4k.site.screenshots`. The task `site` runs it in the directory of this module.
 */
fun main(args: Array<String>) {
    Site(File(".")).write(File(args.single()), File(System.getProperty("rego4k.site.screenshots")))
}
