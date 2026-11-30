package rego4k.bundles

import rego4k.Rego
import rego4k.encoding.JsonReader
import rego4k.encoding.JsonWriter
import rego4k.values.*

/**
 * A bundle with only the rules and the data that [entrypoint] can reach. [entrypoint] is a path in the data document,
 * in the form that `opa build -e` uses: `authz/allow` is `data.authz.allow`, and `authz` is the whole package.
 *
 * For example, a shared library has many rules, but the `authz/allow` decision uses only some of them:
 * ```rego
 * # lib/roles.rego                                # The shaken bundle keeps this file without `can_audit`:
 * package lib.roles
 *
 * is_admin(user) if user in data.roles.admins     # reachable: authz.allow calls it
 * can_audit(user) if user in data.roles.auditors  # not reachable
 * ```
 * ```
 * val shaken = bundle.shake(rego, "authz/allow")
 * ```
 *
 * The shaken bundle has these files:
 * - Each module that has a reachable rule. It keeps the source text of the reachable rules and their comments,
 *   the `package` declaration, and the imports that the kept rules use. See [shakenSource].
 * - Each data file that has reachable data, with only the reachable data. If the file has only reachable data,
 *   its text does not change. If not, the shaken bundle writes the reachable data again, in the format of the file.
 * - The `.manifest`, with no change.
 *
 * The shaken bundle does not depend on code or data that [entrypoint] cannot reach. Thus a change to unreachable code
 * does not change the bytes of the shaken bundle, and its hash shows only changes to the behaviour of [entrypoint].
 *
 * Use the builtins of [rego] for the bundle: the parser needs `yaml.unmarshal` for `# METADATA` blocks,
 * and YAML data files need `yaml.unmarshal` and `yaml.marshal`.
 *
 * `rego.metadata.chain()` gives the annotations of the packages above a rule. If such an annotation is in a module
 * that has no reachable rule, the shaken bundle does not include it.
 */
fun Bundle.shake(rego: Rego, entrypoint: String): Bundle {
    val modules = modules.mapValues { (name, file) -> rego.parse(name, file) }
    val reachability = Reachability(rego.compileModules(modules.values.toList()).compiled.root)
    reachability.reach(entrypoint.split('/').filter { it.isNotEmpty() })

    val kept = reachability.rules.mapNotNull { r -> r.rule.span?.let { span -> r.rule.location?.file to span } }
        .groupBy({ it.first }, { it.second }).mapValues { it.value.toSet() }
    val shaken = sortedMapOf<String, String>()
    for ((name, module) in modules) shakenSource(files.getValue(name.value), module, kept[name.value].orEmpty())?.let { shaken[name.value] = it }
    for ((path, text) in dataFiles()) shakenDataFile(rego, path, text, reachability.dataPaths)?.let { shaken[path] = it }
    if (shaken.isEmpty()) throw BundleException("the bundle has no rules and no data at the entrypoint $entrypoint")
    files[".manifest"]?.let { shaken[".manifest"] = it }
    return Bundle(shaken)
}

private fun Bundle.dataFiles() = files.filterKeys { Bundle.isDataFile(it) }

private fun List<String>.startsWith(prefix: List<String>) = size >= prefix.size && subList(0, prefix.size) == prefix

/** The text of a data file with only the data at [dataPaths], or null if it has none. */
private fun shakenDataFile(rego: Rego, path: String, text: String, dataPaths: Set<List<String>>): String? {
    val dir = Bundle.dataPath(path)
    val relative = dataPaths.mapNotNull { p ->
        when {
            dir.startsWith(p) -> emptyList()
            p.startsWith(dir) -> p.drop(dir.size)
            else -> null
        }
    }
    if (relative.isEmpty()) return null
    if (relative.any { it.isEmpty() }) return text
    val policy = rego.compileModules(emptyList())
    return if (path.endsWith(".json")) {
        shakenData(JsonReader.parse(text), relative)?.let { JsonWriter.pretty(it, "", "  ") + "\n" }
    } else {
        val value = policy.eval("yaml.unmarshal(input)", Str(text)) ?: throw BundleException("$path is not valid YAML")
        shakenData(value, relative)?.let { (policy.eval("yaml.marshal(input)", it) as Str).value }
    }
}
