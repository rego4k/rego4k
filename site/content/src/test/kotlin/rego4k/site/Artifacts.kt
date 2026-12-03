package rego4k.site

import java.io.File

/** The Maven artifacts of rego4k: `rego4k-` and the path of each module below `modules`, with `-` between the parts. */
object Artifacts {
    private val modules = File("../../modules").walkTopDown().filter { it.resolve("build.gradle.kts").isFile }
        .map { "rego4k-" + it.relativeTo(File("../../modules")).invariantSeparatorsPath.replace('/', '-') }.toSet()

    /** The artifacts of the group `dev.rego4k` that [text] names, but that are not modules of the repository. */
    fun unknown(text: String): List<String> =
        Regex("""dev\.rego4k:(rego4k-[\w-]+)""").findAll(text).map { it.groupValues[1] }.filter { it !in modules }.toList()
}
