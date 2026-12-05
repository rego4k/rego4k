package rego4k.fuzz.records

import java.io.File

/**
 * A [file] of tab-separated values with a line of the [columns]. A row is a map from the column to the value. If the file
 * has other columns, for example because an earlier version of the fuzzer wrote it, a column that it does not have is empty.
 */
class Table(val file: File, val columns: List<String>) {
    fun rows(): List<Map<String, String>> {
        val lines = if (file.isFile) file.readLines().filter { it.isNotEmpty() } else return emptyList()
        val header = lines.first().split('\t')
        return lines.drop(1).map { line -> columns.associateWith { "" } + header.zip(line.split('\t')) }
    }

    /** Adds a row with the [values], in the order of the [columns]. */
    fun append(values: List<Any>) {
        file.parentFile.mkdirs()
        if (!file.isFile) file.writeText(line(columns))
        file.appendText(line(values))
    }

    /** Replaces the file. Each row has its values in the order of the [columns]. */
    fun write(rows: List<List<Any>>) {
        file.parentFile.mkdirs()
        file.writeText(line(columns) + rows.joinToString("") { line(it) })
    }

    private fun line(values: List<Any>): String {
        require(values.size == columns.size) { "a row of ${file.name} needs the columns $columns: $values" }
        return values.joinToString("\t") { it.toString().replace(Regex("[\t\n\r]"), " ") } + "\n"
    }
}
