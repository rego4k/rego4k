package rego4k.yaml.golang

import rego4k.optins.Rego4kVolatile

/**
 * A value that go-yaml decodes into a Go `interface{}`. OPA converts YAML to such a value, then the value to JSON.
 *
 * Two values are equal if they have the same Go type and the same value, as Go compares map keys:
 * the int `1` and the float64 `1` are not equal.
 */
sealed class GoValue {
    /** The Go type, as `%T` and `reflect.TypeOf` write it. */
    abstract val typeName: String

    data object Nil : GoValue() {
        override val typeName = "<nil>"
    }

    data class Bool(val value: Boolean) : GoValue() {
        override val typeName = "bool"
    }

    /** A Go `int`. go-yaml makes an `int` from each integer that fits in 64 bits. */
    data class Int(val value: Long) : GoValue() {
        override val typeName = "int"
    }

    /** A Go `uint64`. go-yaml makes a `uint64` from an integer that is too large for an `int`. */
    @Rego4kVolatile
    data class Uint(val value: ULong) : GoValue() {
        override val typeName = "uint64"
    }

    data class Float(val value: Double) : GoValue() {
        override val typeName = "float64"
    }

    data class Str(val value: String) : GoValue() {
        override val typeName = "string"
    }

    /** A Go `time.Time`, from a scalar with the explicit tag `!!timestamp`. [rfc3339Nano] is its JSON text. */
    data class Time(val rfc3339Nano: String) : GoValue() {
        override val typeName = "time.Time"
    }

    data class Slice(val items: List<GoValue>) : GoValue() {
        override val typeName = "[]interface {}"
    }

    /** A Go map. go-yaml makes a `map[string]interface {}` if each key of the mapping is a string. */
    data class Map(val entries: kotlin.collections.Map<GoValue, GoValue>, val stringKeys: Boolean) : GoValue() {
        override val typeName = if (stringKeys) "map[string]interface {}" else "map[interface {}]interface {}"
    }
}
