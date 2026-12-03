package rego4k.cli.opa

/**
 * The text of `opa test`, changed so that the comparison of [ComparisonWithOpaTest] can compare OPA's text with
 * rego4k's text:
 * - Each time is `(TIME)`, because the times are different in each run.
 * - It renames the vars of the compiler in each result, because the two compilers give them other numbers.
 * - It removes the `Traceback:` of an error and its lines, because rego4k does not record the stack of an error.
 * - It removes the list of the values of a conflict, because the conflict errors of rego4k do not list them.
 * - OPA runs the tests in parallel, so their order changes from run to run. Thus the comparison sorts the results, and
 *   the failures after `FAILURES`. It removes the empty lines at the end of each result, because OPA writes an empty
 *   line before a result when its file is not the file of the result before it.
 */
object TestText {
    /** The parts of the [text] of `opa test`: the sorted results, the sorted failures and the summary. */
    fun normalised(text: String): String {
        val lines = ArrayList<String>()
        var traceback = false
        var conflict = false
        for (line in text.replace(TIME, "(TIME)").lines()) {
            traceback = line == "  Traceback:" || traceback && line.startsWith("    ")
            if (traceback || conflict && CONFLICTING_VALUE.matches(line)) continue
            conflict = CONFLICT.containsMatchIn(line)
            lines += line.removeSuffix(":").takeIf { conflict } ?: line
        }
        val rules = lines.indices.filter { lines[it] == RULE }
        val failures = rules.size >= 2 && lines[rules[0] + 1] == "FAILURES"
        val results = lines.subList(0, rules.firstOrNull() ?: lines.size)
        val failed = if (failures) lines.subList(rules[1] + 1, rules.last()) else emptyList()
        val summary = rules.lastOrNull()?.let { lines.subList(it + 1, lines.size) } ?: lines
        return (blocks(results, LOCATION) + listOf(RULE) + blocks(failed, HEADER) + listOf(RULE) + summary).joinToString("\n")
    }

    /** The [lines] in blocks that each start with a line that [start] matches, without the empty lines at their ends, sorted. */
    private fun blocks(lines: List<String>, start: Regex): List<String> {
        val blocks = ArrayList<StringBuilder>()
        for (line in lines) {
            if (line.matches(start) || blocks.isEmpty()) blocks += StringBuilder()
            blocks.last().append(line).append('\n')
        }
        return blocks.map { renamed(it.toString().trimEnd('\n')) }.sorted()
    }

    /** The [block] with the vars of the compiler renamed in the order of their first use: `__local0__`, `__local1__`, ... */
    private fun renamed(block: String): String {
        val names = LinkedHashMap<String, String>()
        return LOCAL.replace(block) { names.getOrPut(it.value) { "__local${names.size}__" } }
    }

    private val TIME = Regex("""\((\d+h)?(\d+m)?\d+(\.\d+)?(ns|µs|ms|s)\)""")
    private val RULE = "-".repeat(80)
    private val LOCATION = Regex("""\S+:\d+:""")
    private val CONFLICT = Regex("""produced conflicting values( for the same inputs)?:$""")
    private val CONFLICTING_VALUE = Regex("""  .* at \S+:\d+|  \.\.\.""")
    private val LOCAL = Regex("""__local\d+__""")
    private val HEADER = Regex("""data\.\S+: (PASS|FAIL|ERROR|SKIPPED).*""")
}
