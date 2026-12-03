package rego4k.server.shaking.api

import com.ubertob.kondor.json.JAny
import com.ubertob.kondor.json.JsonStyle
import com.ubertob.kondor.json.array
import com.ubertob.kondor.json.bool
import com.ubertob.kondor.json.jsonnode.JsonNodeObject
import com.ubertob.kondor.json.num
import com.ubertob.kondor.json.obj
import com.ubertob.kondor.json.str
import org.http4k.format.autoBody

// The Kondor converters of the body of the dry run. The JSON has the names of the properties of the classes.

private object JDryRunBody : JAny<DryRunBody>() {
    private val bundle by str(DryRunBody::bundle)
    private val entrypoints by array(DryRunBody::entrypoints)
    private val builtins by array(DryRunBody::builtins)
    private val counts by obj(JDryRunCounts, DryRunBody::counts)
    private val removedFiles by array(DryRunBody::removedFiles)
    private val files by array(JFileBody, DryRunBody::files)

    override fun JsonNodeObject.deserializeOrThrow() = DryRunBody(+bundle, +entrypoints, +builtins, +counts, +removedFiles, +files)
}

private object JDryRunCounts : JAny<DryRunCounts>() {
    private val keptLines by num(DryRunCounts::keptLines)
    private val deletedLines by num(DryRunCounts::deletedLines)
    private val addedLines by num(DryRunCounts::addedLines)
    private val keptFiles by num(DryRunCounts::keptFiles)
    private val removedFiles by num(DryRunCounts::removedFiles)

    override fun JsonNodeObject.deserializeOrThrow() = DryRunCounts(+keptLines, +deletedLines, +addedLines, +keptFiles, +removedFiles)
}

private object JFileBody : JAny<FileBody>() {
    private val path by str(FileBody::path)
    private val removed by bool(FileBody::removed)
    private val keptLines by num(FileBody::keptLines)
    private val deletedLines by num(FileBody::deletedLines)
    private val addedLines by num(FileBody::addedLines)
    private val lines by array(JLineBody, FileBody::lines)
    private val shaken by str(FileBody::shaken)

    override fun JsonNodeObject.deserializeOrThrow() = FileBody(+path, +removed, +keptLines, +deletedLines, +addedLines, +lines, +shaken)
}

private object JLineBody : JAny<LineBody>() {
    private val change by str(LineBody::change)
    private val text by str(LineBody::text)
    private val row by num(LineBody::row)
    private val shakenRow by num(LineBody::shakenRow)

    override fun JsonNodeObject.deserializeOrThrow() = LineBody(+change, +text, +row, +shakenRow)
}

/** The body of the dry run of tree shaking, as JSON. A null property is not in the JSON. */
val dryRunBody = JDryRunBody.autoBody("The dry run of tree shaking: the lines that tree shaking keeps, deletes and adds in each file", renderStyle = JsonStyle.compact).toLens()
