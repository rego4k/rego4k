package rego4k.bundles.files

import rego4k.Rego
import rego4k.bundles.errors.BundleException
import rego4k.encodings.JsonReader
import rego4k.values.*

/** The text of a data file in a bundle: JSON or YAML. [DataFileName] tells which. */
@JvmInline
value class DataFile(val text: String) {
    /** The document in the file. A YAML file needs the `yaml.unmarshal` builtin in [rego] (`Builtins.yaml`, in `rego4k-builtins-yaml`). */
    fun document(name: DataFileName, rego: Rego): Value = try {
        if (name.isJson) JsonReader.parse(text)
        else rego.compileModules(emptyList()).eval("yaml.unmarshal(input)", Str(text)) ?: throw BundleException("$name is not valid YAML")
    } catch (e: JsonReader.JsonError) {
        throw BundleException("$name is not valid JSON: ${e.message}", e)
    }

    companion object {
        /** A YAML data file that holds [document]. It needs the `yaml.marshal` builtin in [rego]. */
        fun yaml(document: Value, rego: Rego): DataFile =
            DataFile((rego.compileModules(emptyList()).eval("yaml.marshal(input)", document) as Str).value)
    }
}
