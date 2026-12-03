package rego4k.site

import java.io.File

/** Writes the website into the directory of the argument. The task `site` runs it in the directory of this module. */
fun main(args: Array<String>) {
    Site(File(".")).write(File(args.single()))
}
