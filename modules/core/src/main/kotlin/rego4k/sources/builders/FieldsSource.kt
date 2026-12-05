package rego4k.sources.builders

import rego4k.sources.Node
import rego4k.sources.Source
import rego4k.values.Str
import rego4k.values.Value
import java.util.function.Supplier

/**
 * An object with the keys of [fields]. The source of a key is made only when the policy reads the key, and only one time.
 * Thus a fetch in a field runs only for a policy that needs it. Make a new source for each evaluation, because it keeps
 * what it fetched.
 *
 * ```
 * val input = FieldsSource(mapOf(
 *     "method" to { ValueSource(Str(request.method.name)) },
 *     "user" to { Jackson.sourceOf(users.load(request.userId)) },
 * ))
 * ```
 */
class FieldsSource(private val fields: Map<String, () -> Source>) : Source {
    private val sources = HashMap<String, Source>()

    override fun node(path: List<Value>): Node {
        if (path.isEmpty()) return Node.Object { fields.keys.map(::Str).toSet() }
        val key = (path[0] as? Str)?.value ?: return Node.Absent
        val field = fields[key] ?: return Node.Absent
        return sources.getOrPut(key, field).node(path.drop(1))
    }

    companion object {
        /** Creates a [FieldsSource] from Java [Supplier]s. */
        @JvmStatic
        fun of(fields: Map<String, Supplier<Source>>): FieldsSource =
            FieldsSource(fields.mapValues { (_, supplier) -> supplier::get })
    }
}
