package rego4k.bundles.shaking.datafiles

import rego4k.Rego
import rego4k.bundles.files.DataFile
import rego4k.bundles.files.DataFileName
import rego4k.optins.Rego4kVolatile

/**
 * The data file with only the data at [dataPaths], or null if it has none.
 * A JSON file keeps the original text of the kept values. A YAML file gets the kept data again, as YAML.
 */
@Rego4kVolatile fun shakenDataFile(rego: Rego, name: DataFileName, file: DataFile, dataPaths: Set<List<String>>): DataFile? {
    val dir = name.dataPath
    val relative = dataPaths.mapNotNull { p ->
        when {
            dir.startsWith(p) -> emptyList()
            p.startsWith(dir) -> p.drop(dir.size)
            else -> null
        }
    }
    if (relative.isEmpty()) return null
    if (relative.any { it.isEmpty() }) return file
    val document = file.document(name, rego)
    return if (name.isJson) shakenJson(file.text, relative)?.let { DataFile(it) }
    else shakenData(document, relative)?.let { DataFile.yaml(it, rego) }
}

private fun List<String>.startsWith(prefix: List<String>) = size >= prefix.size && subList(0, prefix.size) == prefix
