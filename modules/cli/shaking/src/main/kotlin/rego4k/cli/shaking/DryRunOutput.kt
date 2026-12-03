package rego4k.cli.shaking

import rego4k.bundles.shaking.dryruns.DryRun
import rego4k.bundles.shaking.dryruns.DryRunFile
import rego4k.bundles.shaking.dryruns.LineChange
import rego4k.encodings.JsonWriter
import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value

/** The output of `rego4k shake --dry-run`: the [DryRun] as text, or as JSON. */
object DryRunOutput {
    /**
     * The dry run as text. Each file has a line with its path and its counts, then its lines: a kept line starts with two
     * spaces, a deleted line with `- `, and an added line with `+ `. An empty line has only the mark, with no spaces. The
     * last lines have the counts and the builtins:
     * ```
     * authz/policy.rego: 6 kept, 2 deleted, 0 added
     *   package authz
     * - unused := 1
     * lib/time.rego: removed, 4 deleted
     * - package lib.time
     * ...
     * 6 lines kept, 6 deleted, 0 added. 1 file kept, 1 removed.
     * builtins: internal.member_2
     * ```
     */
    fun pretty(dryRun: DryRun): String = buildString {
        for (file in dryRun.files) {
            val counts = if (file.removed) "removed, ${file.deletedLines} deleted" else "${file.keptLines} kept, ${file.deletedLines} deleted, ${file.addedLines} added"
            append("${file.path}: $counts\n")
            for (line in file.lines) {
                val mark = MARKS.getValue(line.change)
                append(if (line.text.isEmpty()) mark.trimEnd() else mark + line.text).append('\n')
            }
        }
        append("${dryRun.keptLines} lines kept, ${dryRun.deletedLines} deleted, ${dryRun.addedLines} added. ")
        append("${dryRun.keptFiles} ${if (dryRun.keptFiles == 1) "file" else "files"} kept, ${dryRun.removedFiles} removed.\n")
        append("builtins: ${dryRun.builtins.joinToString(", ")}\n")
    }

    /**
     * The dry run for the [entrypoints] as JSON, with the members of the dry run of the server (`/v1/shaking` of
     * `rego4k-server-shaking`), without the name of the bundle: `entrypoints`, `builtins`, `counts`, `removedFiles` and
     * `files`. Each file has `path`, `removed`, its counts, `lines` and the `shaken` text. Each line has `change`
     * (`kept`, `deleted` or `added`), `text`, and `row` and `shakenRow` if it has them.
     */
    fun json(entrypoints: List<String>, dryRun: DryRun): String = JsonWriter.pretty(
        Obj.of(
            "entrypoints" to Arr(entrypoints.map(::Str)),
            "builtins" to Arr(dryRun.builtins.map(::Str)),
            "counts" to Obj.of(
                "keptLines" to Num(dryRun.keptLines),
                "deletedLines" to Num(dryRun.deletedLines),
                "addedLines" to Num(dryRun.addedLines),
                "keptFiles" to Num(dryRun.keptFiles),
                "removedFiles" to Num(dryRun.removedFiles),
            ),
            "removedFiles" to Arr(dryRun.files.filter { it.removed }.map { Str(it.path) }),
            "files" to Arr(dryRun.files.map(::json)),
        ),
        "", "  ",
    ) + "\n"

    private fun json(file: DryRunFile): Value = Obj.of(
        "path" to Str(file.path),
        "removed" to Bool(file.removed),
        "keptLines" to Num(file.keptLines),
        "deletedLines" to Num(file.deletedLines),
        "addedLines" to Num(file.addedLines),
        "lines" to Arr(
            file.lines.map { line ->
                Obj.of(
                    "change" to Str(line.change.name.lowercase()),
                    "text" to Str(line.text),
                    *listOfNotNull(line.row?.let { "row" to Num(it) }, line.shakenRow?.let { "shakenRow" to Num(it) }).toTypedArray(),
                )
            },
        ),
        *listOfNotNull(file.shaken?.let { "shaken" to Str(it) }).toTypedArray(),
    )

    private val MARKS = mapOf(LineChange.KEPT to "  ", LineChange.DELETED to "- ", LineChange.ADDED to "+ ")
}
