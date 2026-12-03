package rego4k.server.shaking.api

import rego4k.bundles.shaking.dryruns.DryRun
import rego4k.bundles.shaking.dryruns.DryRunFile
import rego4k.bundles.shaking.dryruns.DryRunLine
import rego4k.signing.verifier.bundles.BundleName

/**
 * The body of the response of the dry run of tree shaking: the [bundle] and the [entrypoints] of the request, the
 * [builtins] that the shaken bundle needs, the [counts], the paths of the [removedFiles], and each module and data file
 * with its lines (see [DryRun]).
 */
data class DryRunBody(
    val bundle: String,
    val entrypoints: List<String>,
    val builtins: List<String>,
    val counts: DryRunCounts,
    val removedFiles: List<String>,
    val files: List<FileBody>,
) {
    companion object {
        /** The body of the [dryRun] of the bundle with the [name] for the [entrypoints]. */
        fun of(name: BundleName, entrypoints: List<String>, dryRun: DryRun) = DryRunBody(
            name.value,
            entrypoints,
            dryRun.builtins.toList(),
            DryRunCounts(dryRun.keptLines, dryRun.deletedLines, dryRun.addedLines, dryRun.keptFiles, dryRun.removedFiles),
            dryRun.files.filter { it.removed }.map { it.path },
            dryRun.files.map(FileBody::of),
        )
    }
}

/** The numbers of the lines and of the files of a [DryRunBody]. */
data class DryRunCounts(val keptLines: Int, val deletedLines: Int, val addedLines: Int, val keptFiles: Int, val removedFiles: Int)

/**
 * A file of a [DryRunBody]: its [path], whether tree shaking [removed] it, the numbers of its lines, its [lines], and its
 * [shaken] text, or null if it is removed.
 */
data class FileBody(
    val path: String,
    val removed: Boolean,
    val keptLines: Int,
    val deletedLines: Int,
    val addedLines: Int,
    val lines: List<LineBody>,
    val shaken: String?,
) {
    companion object {
        fun of(file: DryRunFile) =
            FileBody(file.path, file.removed, file.keptLines, file.deletedLines, file.addedLines, file.lines.map(LineBody::of), file.shaken)
    }
}

/**
 * A line of a [FileBody]: the [change] (`kept`, `deleted` or `added`), the [text], the [row] in the original text and
 * the [shakenRow] in the shaken text, from 1. An added line has no [row], and a deleted line has no [shakenRow].
 */
data class LineBody(val change: String, val text: String, val row: Int?, val shakenRow: Int?) {
    companion object {
        fun of(line: DryRunLine) = LineBody(line.change.name.lowercase(), line.text, line.row, line.shakenRow)
    }
}
