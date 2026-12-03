package rego4k.bundles.shaking.dryruns

/**
 * A file of a bundle in a [DryRun]: its [path], its [original] text, and its [shaken] text, or null if the shaken
 * bundle does not have the file.
 *
 * The shaken text is not always the original text with some lines deleted. Tree shaking puts a blank line between the
 * parts of a module, moves a `# METADATA` block to the rule that it belongs to, writes again the objects above the kept
 * values of a JSON file, and writes a YAML file again. Thus [lines] compares the two texts line by line: each line of the
 * original is kept or deleted, and each line of the shaken text that is not a kept line is added.
 */
data class DryRunFile(val path: String, val original: String, val shaken: String?) {
    /**
     * The lines of the [original] and the [shaken] text, in order: the kept lines, the deleted lines and the added lines.
     * The kept lines are a longest sequence of lines that the two texts have in common, so there are as few deleted and
     * added lines as possible. If the file is [removed], each line is deleted.
     */
    val lines: List<DryRunLine> = lineChanges(original, shaken.orEmpty())

    /** True if the shaken bundle does not have the file. */
    val removed: Boolean get() = shaken == null

    val keptLines: Int get() = lines.count { it.change == LineChange.KEPT }
    val deletedLines: Int get() = lines.count { it.change == LineChange.DELETED }
    val addedLines: Int get() = lines.count { it.change == LineChange.ADDED }
}

/**
 * A line of a [DryRunFile]: its [text], what tree shaking does to it, its [row] in the original text (from 1, or null
 * for an added line), and its [shakenRow] in the shaken text (from 1, or null for a deleted line).
 */
data class DryRunLine(val change: LineChange, val text: String, val row: Int?, val shakenRow: Int?)

/** What tree shaking does to a line of a file. */
enum class LineChange {
    /** The shaken text has the line of the original text. */
    KEPT,

    /** The shaken text does not have the line of the original text. */
    DELETED,

    /** The shaken text has a line that is not a line of the original text, for example a blank line between two kept rules. */
    ADDED,
}
