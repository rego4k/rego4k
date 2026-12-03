package rego4k.soak.batches

import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** One mutant in the report of PIT: its [status], and the [line] and the [mutator] of the change. */
data class Mutant(val status: String, val className: String, val line: Int, val mutator: String, val description: String)

/** Reads the mutants of `mutations.xml` in the [directory] of a batch. If PIT found no mutants, the file does not exist. */
fun mutants(directory: File): List<Mutant> {
    val xml = File(directory, "mutations.xml")
    if (!xml.isFile) return emptyList()
    val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml).getElementsByTagName("mutation")
    return (0 until nodes.length).map { i ->
        val e = nodes.item(i) as Element
        fun text(tag: String) = e.getElementsByTagName(tag).item(0)?.textContent ?: ""
        Mutant(e.getAttribute("status"), text("mutatedClass"), text("lineNumber").toIntOrNull() ?: 0, text("mutator").substringAfterLast('.'), text("description"))
    }
}

/** The counts of the mutants of a batch, by their status. PIT counts a mutant that is [timedOut] as killed. */
data class Score(val killed: Int, val survived: Int, val noCoverage: Int, val timedOut: Int, val runErrors: Int) {
    val columns get() = listOf(killed, survived, noCoverage, timedOut, runErrors)

    companion object {
        /**
         * The counts of the [mutants]. A run error is a mutant that PIT could not examine: the minion died of memory
         * (`MEMORY_ERROR`), it stopped (`RUN_ERROR`), or the mutated class was not valid (`NON_VIABLE`).
         */
        fun of(mutants: List<Mutant>): Score {
            val counts = mutants.groupingBy { it.status }.eachCount()
            fun count(status: String) = counts[status] ?: 0
            return Score(count("KILLED"), count("SURVIVED"), count("NO_COVERAGE"), count("TIMED_OUT"),
                mutants.size - count("KILLED") - count("SURVIVED") - count("NO_COVERAGE") - count("TIMED_OUT"))
        }
    }
}
