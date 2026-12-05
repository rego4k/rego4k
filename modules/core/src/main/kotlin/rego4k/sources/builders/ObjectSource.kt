package rego4k.sources.builders

import rego4k.sources.Source
import rego4k.sources.ValueSource
import rego4k.values.Bool
import rego4k.values.Null
import rego4k.values.Num
import rego4k.values.Str
import rego4k.values.Value
import java.math.BigDecimal
import kotlin.properties.PropertyDelegateProvider
import kotlin.properties.ReadOnlyProperty

/**
 * The source of an object of the Kotlin class [T], in the style of a Kondor converter. Each property names a key, and
 * the getter of the key runs only when the policy reads the key. A `null` is JSON `null`.
 *
 * ```
 * object UserSource : ObjectSource<User>() {
 *     val name by str(User::name)
 *     val manager by obj({ directory.manager(it.id) }, UserSource)   // a fetch only for a policy that reads the manager
 * }
 * val input = UserSource.of(user)
 * ```
 */
abstract class ObjectSource<T> {
    private val fields = LinkedHashMap<String, (T) -> Source>()

    /** A key whose value is the source that [source] gives for the object. */
    protected fun field(source: (T) -> Source): PropertyDelegateProvider<ObjectSource<T>, ReadOnlyProperty<ObjectSource<T>, String>> =
        PropertyDelegateProvider { _, property ->
            fields[property.name] = source
            ReadOnlyProperty { _, _ -> property.name }
        }

    /** A key whose value is the [Value] that [get] gives. */
    protected fun value(get: (T) -> Value?) = field { ValueSource(get(it) ?: Null) }

    protected fun str(get: (T) -> String?) = value { get(it)?.let(::Str) }
    protected fun bool(get: (T) -> Boolean?) = value { get(it)?.let { b -> Bool(b) } }
    protected fun num(get: (T) -> BigDecimal?) = value { get(it)?.let(::Num) }

    /** A key whose value is the object that [get] gives, with the keys of [source]. */
    protected fun <C> obj(get: (T) -> C?, source: ObjectSource<C>) = field { get(it)?.let(source::of) ?: ValueSource(Null) }

    /** The source of the object [value]. */
    fun of(value: T): Source = FieldsSource(fields.mapValues { (_, source) -> { source(value) } })
}
