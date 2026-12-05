package rego4k.fuzz.records

import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Properties

/** What a reader needs to judge a run: the [commit] of rego4k, the versions of [opa] and the [jdk], the [machine], and the [start]. */
data class RunFacts(val commit: String, val opa: String, val jdk: String, val machine: String, val start: Instant) {
    /** Writes the facts to the [directory] of a run. */
    fun write(directory: File) {
        val properties = Properties()
        mapOf("commit" to commit, "opa" to opa, "jdk" to jdk, "machine" to machine, "start" to start.toString()).forEach(properties::setProperty)
        directory.mkdirs()
        File(directory, FILE).writer().use { properties.store(it, null) }
    }

    companion object {
        private const val FILE = "facts.properties"

        fun exists(directory: File) = File(directory, FILE).isFile

        /** The facts that [write] wrote to the [directory] of a run. */
        fun read(directory: File): RunFacts {
            val file = File(directory, FILE)
            val properties = Properties().apply { file.reader().use { load(it) } }
            fun value(name: String) = properties.getProperty(name) ?: error("$file has no $name")
            return RunFacts(value("commit"), value("opa"), value("jdk"), value("machine"), Instant.parse(value("start")))
        }

        /** The facts of this process, with the binary [opa]. The commit is the one that Git has checked out. */
        fun current(opa: File): RunFacts {
            val changed = output("git", "status", "--porcelain", "--untracked-files=no").isNotEmpty()
            return RunFacts(
                commit = output("git", "rev-parse", "--short=10", "HEAD") + if (changed) " with changes" else "",
                opa = output(opa.absolutePath, "version").lineSequence().first().removePrefix("Version: "),
                jdk = "${System.getProperty("java.vendor")} ${System.getProperty("java.version")}",
                machine = "${System.getProperty("os.name")} ${System.getProperty("os.arch")}, ${Machine.processors} processors, ${Machine.gigabytes(Machine.totalMemory())} GB of memory",
                start = Instant.now().truncatedTo(ChronoUnit.SECONDS),
            )
        }

        private fun output(vararg command: String): String =
            ProcessBuilder(*command).redirectError(ProcessBuilder.Redirect.DISCARD).start().inputStream.bufferedReader().use { it.readText() }.trim()
    }
}
